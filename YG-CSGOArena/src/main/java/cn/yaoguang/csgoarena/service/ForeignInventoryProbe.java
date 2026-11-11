package cn.yaoguang.csgoarena.service;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Soft probes for Duels pit / match so CSGO does not snapshot an already-cleared kit.
 * YG-BridgePractice has no public session getter yet — that plugin should softdepend
 * {@link cn.yaoguang.csgoarena.port.InventoryLeasePort} in the other session.
 */
public final class ForeignInventoryProbe {
    private final Plugin plugin;

    public ForeignInventoryProbe(Plugin plugin) {
        this.plugin = plugin;
    }

    public boolean inForeignZone(Player player) {
        return player != null && (inDuelsPit(player) || inDuelsMatch(player) || inBridgePractice(player));
    }

    public ForeignCapturePolicy.ParkedPack parkedPack(Player player) {
        if (player == null) return ForeignCapturePolicy.ParkedPack.UNKNOWN;
        ForeignCapturePolicy.ParkedPack duels = duelsParked(player.getUniqueId());
        ForeignCapturePolicy.ParkedPack practice = practiceParked(player.getUniqueId());
        if (duels == ForeignCapturePolicy.ParkedPack.PRESENT
                || practice == ForeignCapturePolicy.ParkedPack.PRESENT) {
            return ForeignCapturePolicy.ParkedPack.PRESENT;
        }
        if (duels == ForeignCapturePolicy.ParkedPack.UNKNOWN
                || practice == ForeignCapturePolicy.ParkedPack.UNKNOWN) {
            return ForeignCapturePolicy.ParkedPack.UNKNOWN;
        }
        return ForeignCapturePolicy.ParkedPack.ABSENT;
    }

    public String describeParked(Player player) {
        java.util.UUID uuid = player == null ? null : player.getUniqueId();
        return "duels=" + duelsParked(uuid) + " practice=" + practiceParked(uuid)
                + " zone=" + inForeignZone(player);
    }

    private ForeignCapturePolicy.ParkedPack duelsParked(java.util.UUID playerId) {
        try {
            Plugin duels = plugin.getServer().getPluginManager().getPlugin("Duels");
            if (duels == null || !duels.isEnabled()) return ForeignCapturePolicy.ParkedPack.ABSENT;
            Object pit = duels.getClass().getMethod("getPitManager").invoke(duels);
            if (pit == null) return ForeignCapturePolicy.ParkedPack.ABSENT;
            Object result = pit.getClass().getMethod("hasOwnedSnapshot", java.util.UUID.class)
                    .invoke(pit, playerId);
            return Boolean.TRUE.equals(result)
                    ? ForeignCapturePolicy.ParkedPack.PRESENT
                    : ForeignCapturePolicy.ParkedPack.ABSENT;
        } catch (NoSuchMethodException missing) {
            return ForeignCapturePolicy.ParkedPack.UNKNOWN;
        } catch (ReflectiveOperationException ignored) {
            return ForeignCapturePolicy.ParkedPack.UNKNOWN;
        }
    }

    private ForeignCapturePolicy.ParkedPack practiceParked(java.util.UUID playerId) {
        try {
            Plugin practice = plugin.getServer().getPluginManager().getPlugin("YG-BridgePractice");
            if (practice == null || !practice.isEnabled()) return ForeignCapturePolicy.ParkedPack.ABSENT;
            try {
                Object result = practice.getClass().getMethod("hasParkedSnapshot", java.util.UUID.class)
                        .invoke(practice, playerId);
                return Boolean.TRUE.equals(result)
                        ? ForeignCapturePolicy.ParkedPack.PRESENT
                        : ForeignCapturePolicy.ParkedPack.ABSENT;
            } catch (NoSuchMethodException ignored) {
            }
            Object sessions = practice.getClass().getMethod("getSessions").invoke(practice);
            if (sessions == null) return ForeignCapturePolicy.ParkedPack.ABSENT;
            try {
                Object result = sessions.getClass().getMethod("hasParkedSnapshot", java.util.UUID.class)
                        .invoke(sessions, playerId);
                return Boolean.TRUE.equals(result)
                        ? ForeignCapturePolicy.ParkedPack.PRESENT
                        : ForeignCapturePolicy.ParkedPack.ABSENT;
            } catch (NoSuchMethodException ignored) {
            }
            Object loaded = sessions.getClass().getMethod("load", java.util.UUID.class)
                    .invoke(sessions, playerId);
            return loaded != null
                    ? ForeignCapturePolicy.ParkedPack.PRESENT
                    : ForeignCapturePolicy.ParkedPack.ABSENT;
        } catch (NoSuchMethodException missing) {
            return ForeignCapturePolicy.ParkedPack.UNKNOWN;
        } catch (ReflectiveOperationException ignored) {
            return ForeignCapturePolicy.ParkedPack.UNKNOWN;
        }
    }

    /**
     * After CSGO leaves a player who has no Arena journal, apply the parked
     * Practice/Duels survival snapshot on this entity thread.
     */
    public boolean restoreParkedPacks(Player player) {
        if (player == null || !player.isOnline()) return false;
        boolean practice = restorePractice(player);
        boolean duels = restoreDuels(player);
        if (practice || duels) {
            plugin.getLogger().info("[Arena] Restored parked pack for " + player.getName()
                    + " practice=" + practice + " duels=" + duels);
        }
        return practice || duels;
    }

    private boolean restorePractice(Player player) {
        try {
            Plugin practice = plugin.getServer().getPluginManager().getPlugin("YG-BridgePractice");
            if (practice == null || !practice.isEnabled()) return false;
            try {
                Object result = practice.getClass().getMethod("restoreAfterForeign", Player.class)
                        .invoke(practice, player);
                return Boolean.TRUE.equals(result);
            } catch (NoSuchMethodException missing) {
                Object sessions = practice.getClass().getMethod("getSessions").invoke(practice);
                if (sessions == null) return false;
                try {
                    Object result = sessions.getClass().getMethod("restoreAfterForeign", Player.class)
                            .invoke(sessions, player);
                    return Boolean.TRUE.equals(result);
                } catch (NoSuchMethodException older) {
                    Object result = sessions.getClass().getMethod("restoreNow", Player.class)
                            .invoke(sessions, player);
                    return Boolean.TRUE.equals(result);
                }
            }
        } catch (ReflectiveOperationException ex) {
            plugin.getLogger().warning("[Arena] Practice parked restore failed for "
                    + player.getName() + ": " + ex.getMessage());
            return false;
        }
    }

    private boolean restoreDuels(Player player) {
        try {
            Plugin duels = plugin.getServer().getPluginManager().getPlugin("Duels");
            if (duels == null || !duels.isEnabled()) return false;
            Object pit = duels.getClass().getMethod("getPitManager").invoke(duels);
            if (pit == null) return false;
            try {
                Object result = pit.getClass().getMethod("restoreParkedAfterForeign", Player.class)
                        .invoke(pit, player);
                return Boolean.TRUE.equals(result);
            } catch (NoSuchMethodException older) {
                Object result = pit.getClass().getMethod("tryRestoreParked", Player.class)
                        .invoke(pit, player);
                return Boolean.TRUE.equals(result);
            }
        } catch (ReflectiveOperationException ex) {
            plugin.getLogger().warning("[Arena] Duels parked restore failed for "
                    + player.getName() + ": " + ex.getMessage());
            return false;
        }
    }

    private boolean inDuelsPit(Player player) {
        try {
            Plugin duels = plugin.getServer().getPluginManager().getPlugin("Duels");
            if (duels == null || !duels.isEnabled()) return false;
            Object pit = duels.getClass().getMethod("getPitManager").invoke(duels);
            if (pit == null) return false;
            Object result = pit.getClass().getMethod("isInPit", Player.class).invoke(pit, player);
            return Boolean.TRUE.equals(result);
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private boolean inDuelsMatch(Player player) {
        try {
            Plugin duels = plugin.getServer().getPluginManager().getPlugin("Duels");
            if (duels == null || !duels.isEnabled()) return false;
            Object arenas = duels.getClass().getMethod("getArenaManager").invoke(duels);
            if (arenas == null) return false;
            Object result = arenas.getClass().getMethod("isInMatch", Player.class).invoke(arenas, player);
            return Boolean.TRUE.equals(result);
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private boolean inBridgePractice(Player player) {
        try {
            Plugin practice = plugin.getServer().getPluginManager().getPlugin("YG-BridgePractice");
            if (practice == null || !practice.isEnabled()) return false;
            try {
                Object result = practice.getClass().getMethod("inPractice", java.util.UUID.class)
                        .invoke(practice, player.getUniqueId());
                return Boolean.TRUE.equals(result);
            } catch (NoSuchMethodException missing) {
                Object sessions = practice.getClass().getMethod("getSessions").invoke(practice);
                if (sessions == null) return false;
                Object result = sessions.getClass().getMethod("inPractice", java.util.UUID.class)
                        .invoke(sessions, player.getUniqueId());
                return Boolean.TRUE.equals(result);
            }
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }
}
