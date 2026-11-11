package cn.yaoguang.csgoarena.shop;

import java.util.Locale;

/**
 * One occupancy / buy-limit family for CSGO nades. HE, flash and smoke are
 * independent; C4 is never a shop nade slot.
 */
public enum GrenadeKind {
    HE,
    FLASH,
    SMOKE,
    C4,
    NONE;

    public boolean isNade() {
        return this == HE || this == FLASH || this == SMOKE;
    }

    public static GrenadeKind of(String id) {
        if (id == null || id.isBlank()) return NONE;
        String lower = id.toLowerCase(Locale.ROOT);
        if (lower.contains("c4") || lower.endsWith(":bomb") || lower.contains("bomb")) return C4;
        if (lower.contains("flash") || lower.contains("stun")) return FLASH;
        if (lower.contains("smoke")) return SMOKE;
        if (lower.contains("m67") || lower.contains("hegrenade") || lower.contains("explode")
                || lower.contains("molotov") || lower.contains("incgrenade")
                || lower.contains("grenade")) {
            return HE;
        }
        return NONE;
    }
}
