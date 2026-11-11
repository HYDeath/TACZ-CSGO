package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.domain.RoundPhase;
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

/** CS2 fall curve only while the player is in a LIVE arena round. */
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
        double damage = Cs2FallDamage.applied(player.getFallDistance());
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
        double damage = Cs2FallDamage.applied(distance);
        if (damage <= 0.0) return;
        player.damage(damage);
        playHurt(player, damage);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        airborne.remove(event.getPlayer().getUniqueId());
    }

    private static void playHurt(Player player, double damage) {
        if (damage >= 5.0) {
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT, 1.0f, 0.8f);
        }
    }

    private boolean inLiveRound(Player player) {
        var session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null || session.state() != RoomState.LIVE) return false;
        return session.match().flatMap(match -> match.currentRound())
                .map(round -> round.phase() == RoundPhase.LIVE)
                .orElse(false);
    }
}
