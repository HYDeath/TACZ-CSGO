package cn.yaoguang.csgoarena.service;

import java.util.OptionalInt;

/**
 * Admin-only inventory backup rollback rules. Players never self-restore.
 * Slot 1 is the newest archived history copy ({@link #MAX_SLOTS} retained).
 */
public final class AdminInventoryBackupPolicy {
    public static final int MAX_SLOTS = 10;

    public enum Refuse { NONE, IN_CSGO, OTHER_ZONE }

    private AdminInventoryBackupPolicy() {
    }

    public static Refuse refuseRestore(boolean inCsgoRoom, boolean otherZone) {
        if (inCsgoRoom) return Refuse.IN_CSGO;
        if (otherZone) return Refuse.OTHER_ZONE;
        return Refuse.NONE;
    }

    /** Blank means slot 1. Out-of-range or non-numeric values are rejected. */
    public static OptionalInt parseSlot(String raw) {
        if (raw == null || raw.isBlank()) return OptionalInt.of(1);
        try {
            int slot = Integer.parseInt(raw.trim());
            if (slot < 1 || slot > MAX_SLOTS) return OptionalInt.empty();
            return OptionalInt.of(slot);
        } catch (NumberFormatException ignored) {
            return OptionalInt.empty();
        }
    }

    public static boolean slotAvailable(int slot, int historyCount) {
        return slot >= 1 && slot <= historyCount && slot <= MAX_SLOTS;
    }
}
