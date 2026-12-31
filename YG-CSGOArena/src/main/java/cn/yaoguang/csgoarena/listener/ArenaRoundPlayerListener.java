package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.ArenaSpectatorService;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.MatchCoordinator;
import cn.yaoguang.csgoarena.service.MatchStats;
import cn.yaoguang.csgoarena.service.C4KillCredit;
import cn.yaoguang.csgoarena.domain.KillFeedEntry;
import cn.yaoguang.csgoarena.service.HitNote;
import cn.yaoguang.csgoarena.service.RoomSession;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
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

    /** Hit points taken from an opponent, for assists and the best players, and from team mates, which is not for free. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)
                || !(event.getDamageSource().getCausingEntity() instanceof Player attacker)) return;
        RoomSession session = fightOf(victim.getUniqueId());
        if (session == null) return;
        double health = Math.min(event.getFinalDamage(), victim.getHealth());
        if (opponents(session, victim.getUniqueId(), attacker.getUniqueId())) {
            session.stats().damage(victim.getUniqueId(), attacker.getUniqueId(), health, org.bukkit.Bukkit.getCurrentTick());
        } else if (coordinator != null && !victim.equals(attacker) && fightOf(attacker.getUniqueId()) == session) {
            coordinator.hurtTeamMate(session, attacker, health);
        }
    }

    /** The kill feed: only the players of the match see who killed whom with what. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeathMessage(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        boolean byBomb = C4KillCredit.consume(victim.getUniqueId());
        RoomSession session = fightOf(victim.getUniqueId());
        if (session == null) {
            if (byBomb) event.deathMessage(Component.text("C4炸死 " + victim.getName()));
            return;
        }
        event.deathMessage(null);
        Player killer = victim.getKiller();
        UUID killerId = killer == null || killer.equals(victim) || !session.contains(killer.getUniqueId())
                ? null : killer.getUniqueId();
        // Whoever is shot and then falls to death was not killed by the bullet.
        HitNote.Hit hit = killerId == null || !killer.equals(event.getDamageSource().getCausingEntity())
                ? null : HitNote.take(victim.getUniqueId(), killerId);
        boolean enemy = killerId != null && opponents(session, victim.getUniqueId(), killerId);
        MatchStats.Assist assist = session.stats().death(victim.getUniqueId(), enemy ? killerId : null,
                hit != null && hit.headshot(), hit == null ? null : hit.itemId(), System.nanoTime());
        KillFeedEntry kill = byBomb
                ? new KillFeedEntry(null, null, person(session, victim.getUniqueId()), KillFeedEntry.BOMB, "C4", 0)
                : killerId == null ? alone(session, event)
                : new KillFeedEntry(person(session, killerId), assist == null ? null : person(session, assist.player()),
                person(session, victim.getUniqueId()), hit == null ? null : hit.itemId(),
                hit == null || hit.weapon() == null ? "击杀" : hit.weapon(),
                (hit == null ? 0 : hit.flags()) | (assist != null && assist.flash() ? KillFeedEntry.FLASH_ASSIST : 0));
        var client = plugin.getArenaClientPort();
        session.participants().keySet().forEach(id -> {
            Player viewer = plugin.getServer().getPlayer(id);
            if (viewer != null && (client == null || !client.sendKill(viewer, kill))) viewer.sendMessage(chatLine(kill));
        });
        var blows = byBomb || killerId == null ? null : session.stats().between(victim.getUniqueId(), killerId);
        if (blows != null && client != null) client.sendDeathDamage(victim, blows);
        if (session.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH) session.stats().newLife(victim.getUniqueId());
    }

    /** Nobody else did it: the own grenade or fire, a fall and the like. */
    private KillFeedEntry alone(RoomSession session, PlayerDeathEvent event) {
        Player victim = event.getEntity();
        HitNote.Hit own = victim.equals(event.getDamageSource().getCausingEntity())
                ? HitNote.take(victim.getUniqueId(), victim.getUniqueId()) : null;
        boolean fell = event.getDamageSource().getDamageType() == org.bukkit.damage.DamageType.FALL;
        return new KillFeedEntry(null, null, person(session, victim.getUniqueId()), own == null ? KillFeedEntry.WORLD : own.itemId(),
                own != null ? own.weapon() : fell ? "坠落" : "", 0);
    }

    /** For clients that cannot draw the feed. */
    static String chatLine(KillFeedEntry kill) {
        String victim = colored(kill.victim());
        if (kill.killer() == null) return kill.weaponName().isEmpty() ? "§7✖ " + victim : "§7[" + kill.weaponName() + "] " + victim;
        return colored(kill.killer()) + (kill.assister() == null ? "" : " §7+ " + (kill.has(KillFeedEntry.FLASH_ASSIST) ? "闪光 " : "") + colored(kill.assister()))
                + " §f[" + kill.weaponName() + "]"
                + (kill.has(KillFeedEntry.BLIND) ? "§7白屏 " : "")
                + (kill.has(KillFeedEntry.NO_SCOPE) ? "§7盲狙 " : "")
                + (kill.has(KillFeedEntry.SMOKE) ? "§7穿烟 " : "")
                + (kill.has(KillFeedEntry.WALL) ? "§7穿墙 " : "")
                + (kill.has(KillFeedEntry.HEADSHOT) ? "§e爆头 " : " ") + victim;
    }

    private static String colored(KillFeedEntry.Person person) {
        return (person.team() == Team.T ? "§c" : person.team() == Team.CT ? "§9" : "§7") + person.name();
    }

    /** The running match this player fights in, or null. */
    private RoomSession fightOf(UUID playerId) {
        return rooms.findByPlayer(playerId)
                .filter(s -> s.state() == RoomState.LIVE || s.state() == RoomState.ROUND_END)
                .filter(s -> s.participant(playerId).map(p -> p.team() != Team.SPECTATOR).orElse(false))
                .orElse(null);
    }

    private static boolean opponents(RoomSession session, UUID a, UUID b) {
        Team teamA = session.participant(a).map(RoomSession.Participant::team).orElse(null);
        Team teamB = session.participant(b).map(RoomSession.Participant::team).orElse(null);
        return Team.enemies(teamA, teamB);
    }

    private KillFeedEntry.Person person(RoomSession session, UUID playerId) {
        Player player = plugin.getServer().getPlayer(playerId);
        return new KillFeedEntry.Person(playerId, player == null ? null : player.getName(),
                session.participant(playerId).map(RoomSession.Participant::team).orElse(Team.SPECTATOR));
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
        // A death counts in every phase: also after the round is decided it costs the
        // equipment, and nobody may be left on the death screen.
        if (observedSession == null || (observedSession.state() != RoomState.LIVE
                && observedSession.state() != RoomState.ROUND_END)) return;
        String observedRoundId = observedSession.match().flatMap(m -> m.currentRound())
                .map(round -> round.id()).orElse(null);
        if (observedRoundId == null) {
            // The warm-up was stopped by an admin, and the first round is still to come.
            victim.getScheduler().run(plugin, task -> {
                if (!victim.isOnline() || !victim.isDead()) return;
                plugin.getRespawnPlace().respawn(victim, coordinator == null ? null : coordinator.spawnLocation(observedSession, victim));
                victim.getScheduler().run(plugin, there -> plugin.getRespawnPlace().back(victim), null);
            }, null);
            return;
        }
        if (coordinator != null && MatchCoordinator.inWarmup(observedSession)) {
            coordinator.respawnInWarmup(observedSession, victim);
            return;
        }
        if (spectators != null) {
            spectators.rememberDeath(victim);
            Player killer = victim.getKiller();
            spectators.lookAtKiller(observedSession, victim, killer != null && observedSession.contains(killer.getUniqueId()) ? killer : null);
        }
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
            if (victim.isDead()) {
                // Before they stand up: nobody sees or hits them there for a moment, and they do not fall.
                if (!aliveNow(observedSession, victimId)) victim.setGameMode(GameMode.SPECTATOR);
                plugin.getRespawnPlace().respawn(victim, spectators == null ? null : spectators.standUpPlace(observedSession, victim));
            }
            // Folia puts the player into the world again a little later: the rest waits until they are there.
            victim.getScheduler().run(plugin, there -> {
                plugin.getRespawnPlace().back(victim);
                if (!victim.isOnline() || aliveNow(observedSession, victimId)) return; // the next round has begun
                victim.setGameMode(GameMode.SPECTATOR);
                if (spectators != null) spectators.attachAfterRespawn(victim);
            }, null);
        }, null);
        if (coordinator != null) {
            plugin.getServer().getGlobalRegionScheduler().run(plugin,
                    task -> coordinator.evaluateLiveRound(observedSession));
        }
    }

    private static boolean aliveNow(RoomSession session, UUID playerId) {
        return session.match().flatMap(match -> match.currentRound())
                .map(round -> session.isAlive(round.id(), playerId)).orElse(false);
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
                } else if (session.state() == RoomState.ROUND_END) {
                    // The match is decided: he sees the result on the map and not at the spawn of the world.
                    Location spawn = coordinator.spawnLocation(session, player);
                    if (spawn != null) event.setRespawnLocation(spawn);
                }
            });
            return;
        }
        if (session.state() != RoomState.LIVE && session.state() != RoomState.ROUND_END) return;
        if (!session.contains(player.getUniqueId())) return;
        boolean alive = aliveNow(session, player.getUniqueId());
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
