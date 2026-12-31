package cn.yaoguang.csgoarena.shop;

import java.util.Locale;

/**
 * One occupancy / buy-limit family for CSGO nades. They are independent of each other (two flashbangs may be
 * carried); a molotov and an incendiary grenade are the same family. C4 is never a shop nade slot.
 */
public enum GrenadeKind {
    HE,
    FLASH,
    SMOKE,
    FIRE,
    DECOY,
    C4,
    NONE;

    /** CS2: at most four grenades in total. */
    public static final int MAX_CARRIED_TOTAL = 4;

    public boolean isNade() {
        return this != C4 && this != NONE;
    }

    /** CS2: two flashbangs, one of every other grenade. */
    public int maxCarry() {
        if (this == FLASH) return 2;
        return isNade() ? 1 : 0;
    }

    public static GrenadeKind of(String id) {
        if (id == null || id.isBlank()) return NONE;
        String lower = id.toLowerCase(Locale.ROOT);
        if (lower.contains("c4") || lower.endsWith(":bomb") || lower.contains("bomb")) return C4;
        if (lower.contains("flash") || lower.contains("stun")) return FLASH;
        if (lower.contains("smoke")) return SMOKE;
        if (lower.contains("molotov") || lower.contains("incendiary") || lower.contains("incgrenade")) return FIRE;
        if (lower.contains("decoy")) return DECOY;
        if (lower.contains("m67") || lower.contains("hegrenade") || lower.contains("explode")
                || lower.contains("grenade")) {
            return HE;
        }
        return NONE;
    }
}
