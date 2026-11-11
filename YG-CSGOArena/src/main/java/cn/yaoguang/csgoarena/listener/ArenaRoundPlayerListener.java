package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.service.ArenaSpectatorService;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.MatchCoordinator;
import cn.yaoguang.csgoarena.service.C4KillCredit;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.UUID;

/** Maintains authoritative per-round alive state independently of economy/loadout wiring. */
public final class ArenaRoundPlayerListener implements Listener {
    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final MatchCoordinator coordinator;
    private final ArenaSpectatorService spectators;

    public ArenaRoundPlayerListener(CsgoArenaPlugin plugin, RoomRegistry rooms) {
        this(plugin, rooms, null, null);
    }

    public ArenaRoundPlayerListener(CsgoArenaPlugin plugin, RoomRegistry rooms, MatchCoordinator coordinator) {
        this(plugin, rooms, coordinator, null);
    }

    public ArenaRoundPlayerListener(CsgoArenaPlugin plugin, RoomRegistry rooms,
                                    MatchCoordinator coordinator, ArenaSpectatorService spectators) {
        this.plugin = plugin;
        this.rooms = rooms;
        this.coordinator = coordinator;
        this.spectators = spectators;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onC4DeathMessage(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        if (!C4KillCredit.consume(victim.getUniqueId())) return;
        String line = "C4炸死 " + victim.getName();
        event.setDeathMessage(line);
        event.deathMessage(Component.text(line));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        UUID victimId = victim.getUniqueId();
        UUID killerId = victim.getKiller() == null ? null : victim.getKiller().getUniqueId();
        var observedSession = rooms.findByPlayer(victimId).orElse(null);
        if (observedSession != null && observedSession.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH) {
            if (coordinator != null) {
                // Ticket-driven: the death only records the kill and issues a
                // respawn ticket. PlayerRespawnEvent claims it and applies state.
                String eventId = victim.getUniqueId() + ":" + System.nanoTime();
                plugin.getServer().getGlobalRegionScheduler().run(plugin, task ->
                        coordinator.handleTdmDeath(observedSession, eventId, killerId, victimId));
            }
            return;
        }
        if (observedSession == null || observedSession.state() != RoomState.LIVE) return;
        String observedRoundId = observedSession.match().flatMap(m -> m.currentRound())
                .filter(round -> round.phase() == RoundPhase.LIVE).map(round -> round.id()).orElse(null);
        if (observedRoundId == null) return;
        if (spectators != null) spectators.rememberDeath(victim);
        Location deathAt = victim.getLocation().clone();
        if (!observedSession.eliminate(observedRoundId, victimId)) return;
        if (coordinator != null) coordinator.refreshCombatSnapshot(observedSession);
        if (plugin.getBombRuntime() != null) {
            plugin.getBombRuntime().publishCorpse(observedSession, victimId,
                    deathAt.getWorld() == null ? "" : deathAt.getWorld().getName(),
                    deathAt.getX(), deathAt.getY(), deathAt.getZ(), deathAt.getYaw());
        }
        if (killerId != null && observedSession.contains(killerId)) {
            var victimTeam = observedSession.participant(victimId).map(p -> p.team()).orElse(null);
            observedSession.participant(killerId).ifPresent(killerState -> {
                if (victimTeam != null && killerState.team() != victimTeam) killerState.rewardState().addKill();
            });
        }
        victim.getScheduler().run(plugin, task -> {
            if (!victim.isOnline()) return;
            if (victim.isDead()) victim.spigot().respawn();
            victim.setGameMode(GameMode.SPECTATOR);
            if (spectators != null) spectators.attach(victim);
        }, null);
        if (coordinator != null) {
            plugin.getServer().getGlobalRegionScheduler().run(plugin,
                    task -> coordinator.evaluateLiveRound(observedSession));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        var session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) return;
        if (session.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH) {
            if (coordinator == null) return;
            // One-shot ticket claim; stale tickets (match over, new match, left
            // room) simply do nothing and the player respawns normally.
            coordinator.claimTdmRespawn(session, player).ifPresentOrElse(spawn -> {
                event.setRespawnLocation(spawn);
                coordinator.applyTdmRespawnState(session, player);
            }, () -> {
                // No valid ticket (duplicate respawn or spawn points missing):
                // still normalize state while the match is live so the player
                // is never stuck half-dead, but never for players outside it.
                if (coordinator.isTdmLive(session) && session.contains(player.getUniqueId())) {
                    coordinator.applyTdmRespawnState(session, player);
                }
            });
            return;
        }
        if (session.state() != RoomState.LIVE && session.state() != RoomState.ROUND_END) return;
        if (!session.contains(player.getUniqueId())) return;
        var round = session.match().flatMap(m -> m.currentRound()).orElse(null);
        boolean alive = round != null && session.isAlive(round.id(), player.getUniqueId());
        Location spawn = null;
        if (alive && coordinator != null) {
            spawn = coordinator.spawnLocation(session, player);
        } else if (spectators != null) {
            spawn = spectators.respawnLocation(session, player);
        }
        if (spawn != null) event.setRespawnLocation(spawn);
        if (!alive) {
            player.getScheduler().run(plugin, task -> {
                if (!player.isOnline()) return;
                player.setGameMode(GameMode.SPECTATOR);
                if (spectators != null) spectators.attach(player);
            }, null);
        }
    }
}
