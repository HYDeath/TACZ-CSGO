package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.service.Cs2FallDamage;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** CS2 fall damage for combatants for as long as their match runs (freeze, live and the post-round linger). */
public final class Cs2FallDamageListener implements Listener {
    private final RoomRegistry rooms;
    private final Set<UUID> airborne = ConcurrentHashMap.newKeySet();

    public Cs2FallDamageListener(RoomRegistry rooms) {
        this.rooms = rooms;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onFall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (!inLiveRound(player)) return;
        double damage = Cs2FallDamage.applied(player.getFallDistance()) * share(player);
        if (damage <= 0.0) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(false);
        event.setDamage(damage);
        playHurt(player, damage);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (!inLiveRound(player)) {
            airborne.remove(id);
            return;
        }
        if (!player.isOnGround()) {
            airborne.add(id);
            return;
        }
        if (!airborne.remove(id)) return;
        double distance = player.getFallDistance();
        if (Cs2FallDamage.vanillaFallEventFires(distance)) return;
        double damage = Cs2FallDamage.applied(distance) * share(player);
        if (damage <= 0.0) return;
        player.damage(damage);
        playHurt(player, damage);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        airborne.remove(event.getPlayer().getUniqueId());
    }

    /** What the room makes of the damage. */
    private double share(Player player) {
        return rooms.findByPlayer(player.getUniqueId())
                .map(session -> session.def().rules().value(cn.yaoguang.csgoarena.domain.RoomRule.FALL_DAMAGE) / 100.0)
                .orElse(1.0);
    }

    private static void playHurt(Player player, double damage) {
        if (damage >= 5.0) {
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT, 1.0f, 0.8f);
        }
    }

    /**
     * Combatants are on 100 health from the first freeze to the end of the match;
     * vanilla's one point per block would be meaningless at any moment of it.
     */
    private boolean inLiveRound(Player player) {
        var session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null || (session.state() != RoomState.LIVE && session.state() != RoomState.ROUND_END)) {
            return false;
        }
        var participant = session.participant(player.getUniqueId()).orElse(null);
        return participant != null && !participant.disconnected()
                && participant.team() != cn.yaoguang.csgoarena.domain.Team.SPECTATOR
                // A deathmatch has no rounds.
                && (session.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH
                || session.match().flatMap(match -> match.currentRound()).isPresent());
    }
}
