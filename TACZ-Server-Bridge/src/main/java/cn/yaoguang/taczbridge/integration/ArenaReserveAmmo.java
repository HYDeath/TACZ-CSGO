package cn.yaoguang.taczbridge.integration;

import java.util.HashMap;
import java.util.Map;

/** CSGO kit spare-ammo policy: two extra magazines, never for knives. */
public final class ArenaReserveAmmo {
    public static final int SPARE_MAGAZINES = 2;

    public record GunNeed(String gunId, String ammoId, int magazineSize) {}

    private ArenaReserveAmmo() {}

    public static boolean needed(String gunId, int magazineSize) {
        if (magazineSize <= 0 || gunId == null || gunId.isBlank()) return false;
        String id = gunId.toLowerCase(java.util.Locale.ROOT);
        return !id.startsWith("cs2knife:") && !id.contains(":knife") && !id.contains("_knife")
                && !id.contains("zeus") && !id.startsWith("x27:");
    }

    public static int spareRounds(int magazineSize) {
        return Math.max(0, magazineSize) * SPARE_MAGAZINES;
    }

    /**
     * Exact reserve target per ammo id. Shared ammo sums across guns
     * (Glock + Tec-9 both 9mm → both magazines × 2).
     */
    public static Map<String, Integer> reserveTargets(Iterable<GunNeed> guns) {
        Map<String, Integer> targets = new HashMap<>();
        if (guns == null) return targets;
        for (GunNeed gun : guns) {
            if (gun == null || !needed(gun.gunId(), gun.magazineSize())) continue;
            if (gun.ammoId() == null || gun.ammoId().isBlank()) continue;
            targets.merge(gun.ammoId(), spareRounds(gun.magazineSize()), Integer::sum);
        }
        return targets;
    }

    /** After a clear-and-grant pass the inventory count must equal {@code target}. */
    public static int normalizedCount(int current, int target) {
        return Math.max(0, target);
    }

    public static boolean isBackpackSlot(int slot) {
        return slot >= 9 && slot <= 35;
    }
}
