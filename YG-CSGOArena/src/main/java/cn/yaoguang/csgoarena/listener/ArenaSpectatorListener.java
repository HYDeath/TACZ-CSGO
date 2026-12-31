package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.service.ArenaSpectatorService;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;

/** Blocks enemy/freecam spectate while a dead combatant is watching the round. */
public final class ArenaSpectatorListener implements Listener {
    private final ArenaSpectatorService spectators;

    public ArenaSpectatorListener(ArenaSpectatorService spectators) {
        this.spectators = spectators;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpectateTeleport(PlayerTeleportEvent event) {
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.SPECTATE) return;
        Player player = event.getPlayer();
        var session = spectators.watchingSession(player);
        if (session == null) return;
        Player mate = nearestPlayer(event);
        if (mate != null && spectators.isLegalTarget(session, player, mate)) return;
        event.setCancelled(true);
        spectators.attach(player);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSneakUnspectate(PlayerToggleSneakEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SPECTATOR) return;
        if (spectators.watchingSession(player) == null) return;
        event.setCancelled(true);
        if (event.isSneaking()) {
            spectators.cycleTeammate(player, 1);
        }
    }

    /** A client drops the camera of somebody it does not know yet: who comes back far away from the mate would stand still. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMateArrives(PlayerTrackEntityEvent event) {
        if (event.getEntity() instanceof Player mate) spectators.arrived(event.getPlayer(), mate);
    }

    private static Player nearestPlayer(PlayerTeleportEvent event) {
        if (event.getTo() == null || event.getTo().getWorld() == null) return null;
        Player closest = null;
        double best = 2.25;
        for (Player other : event.getTo().getWorld().getPlayers()) {
            if (other.equals(event.getPlayer())) continue;
            double dist = other.getLocation().distanceSquared(event.getTo());
            if (dist < best) {
                best = dist;
                closest = other;
            }
        }
        return closest;
    }
}
