package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.objective.C4Variant;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.logging.Level;

/** Central authority for restricted proxy-item acquisition. */
public final class RestrictedItemAcquisitionGate {
    public static final String C4_ID = "lrtactical:c4";
    public static final String ADMIN_PERMISSION = "taczbridge.c4.acquire";

    private final TaczBridgePlugin plugin;

    public RestrictedItemAcquisitionGate(TaczBridgePlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    public boolean canAcquire(Player player, String logicalItemId) {
        // The terrain-destroying C4 is never handed out through Arena: permission only.
        if (C4Variant.isDestroy(logicalItemId)) {
            return permitsDestroy(player.hasPermission(C4Variant.DESTROY_PERMISSION));
        }
        if (!C4_ID.equals(logicalItemId)) return true;
        boolean admin = player.hasPermission(ADMIN_PERMISSION);
        if (admin) return true;
        var registration = plugin.getServer().getServicesManager().getRegistration(
                cn.yaoguang.csgoarena.port.ArenaAcquisitionPort.class);
        if (registration == null) return false;
        try {
            return permitsRestricted(admin,
                    registration.getProvider().canAcquire(player.getUniqueId(), logicalItemId));
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.WARNING,
                    "[TaczBridge] Arena C4 acquisition authorization failed; denied", error);
            return false;
        }
    }

    static boolean permitsRestricted(boolean administrator, boolean arenaParticipant) {
        return administrator || arenaParticipant;
    }

    /** C4-破坏 has no Arena path: it is available to permission holders only. */
    static boolean permitsDestroy(boolean holdsDestroyPermission) {
        return holdsDestroyPermission;
    }
}
