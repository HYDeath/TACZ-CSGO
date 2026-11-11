package cn.yaoguang.csgoarena.storage;

/**
 * Restore order that survives CMI GameMode / per-world inventory swaps.
 * The snapshot pack is authoritative; mode changes must never write an empty
 * survival pack over it.
 */
public final class InventoryRestorePolicy {
    private InventoryRestorePolicy() {}

    public static boolean writeGameModeBeforeInventory() {
        return true;
    }

    public static boolean skipRedundantGameMode(Object current, Object target) {
        return current == target || (current != null && current.equals(target));
    }

    public static boolean restampAfterTeleport() {
        return true;
    }

    public static long delayedRestampTicks() {
        return 1L;
    }

    /** Extra stamp after leaving SPECTATOR so CMI can finish the GameMode swap. */
    public static long spectatorRestampTicks() {
        return 5L;
    }
}
