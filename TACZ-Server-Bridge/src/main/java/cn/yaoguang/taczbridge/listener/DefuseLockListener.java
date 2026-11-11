package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.network.TaczShootHandler;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

/** Plant: freeze XYZ (look allowed). Defuse: lock WASD XZ, sneak/look stay allowed. */
public final class DefuseLockListener implements Listener {
    private final TaczShootHandler shoots;

    public DefuseLockListener(TaczShootHandler shoots) {
        this.shoots = shoots;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;
        if (shoots.isPlanting(event.getPlayer().getUniqueId())) {
            if (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()) return;
            event.setTo(new Location(from.getWorld(), from.getX(), from.getY(), from.getZ(),
                    to.getYaw(), to.getPitch()));
            return;
        }
        if (!shoots.isDefusing(event.getPlayer().getUniqueId())) return;
        if (from.getX() == to.getX() && from.getZ() == to.getZ()) return;
        event.setTo(new Location(from.getWorld(), from.getX(), to.getY(), from.getZ(),
                to.getYaw(), to.getPitch()));
    }
}
