package cn.yaoguang.taczbridge.integration;

import java.util.HashMap;
import java.util.Map;

/**
 * CSGO kit ammo. A gun that maps to a CS2 weapon gets the CS2 magazine size and
 * reserve ammo; any other gun keeps its pack magazine and two spare magazines.
 * Knives and the Zeus get none.
 */
public final class ArenaReserveAmmo {
    public static final int SPARE_MAGAZINES = 2;

    public record GunNeed(String gunId, String ammoId, int magazineSize, int reserveRounds) {
        public GunNeed(String gunId, String ammoId, int magazineSize) {
            this(gunId, ammoId, magazineSize, spareRounds(magazineSize));
        }
    }

    /** Magazine size in a match: the CS2 one when the gun maps to a CS2 weapon. */
    public static int magazine(cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition cs2, int packCapacity) {
        return cs2 != null && cs2.magazine > 0 ? cs2.magazine : packCapacity;
    }

    /** Reserve ammo in a match: the CS2 one when known, else two magazines. */
    public static int reserve(cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition cs2, int magazineSize) {
        return cs2 != null && cs2.reserveAmmo > 0 ? cs2.reserveAmmo : spareRounds(magazineSize);
    }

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
            targets.merge(gun.ammoId(), Math.max(0, gun.reserveRounds()), Integer::sum);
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
