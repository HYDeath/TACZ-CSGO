package cn.yaoguang.taczbridge.damage;

import java.util.Locale;

/** Exact server-authoritative range rule for the Zeus x27. */
public final class ZeusDamageRule {
    public static final String GUN_ID = "x27:zeusx27";
    /** 120 units, m_flRange of weapon_taser. */
    public static final double LETHAL_RANGE = 120.0 * 0.0254;
    /** mp_taser_recharge_time */
    public static final long RECHARGE_TICKS = 30L * 20L;

    /** Whole ticks until {@code readyAt}, at least one. */
    public static long ticksUntil(long readyAt, long now) {
        return Math.max(1L, (readyAt - now + 49L) / 50L);
    }

    private ZeusDamageRule() { }

    public static boolean isZeus(String gunId) {
        return gunId != null && GUN_ID.equals(gunId.toLowerCase(Locale.ROOT));
    }

    public static boolean isLethalHit(String gunId, double hitDistance) {
        return isZeus(gunId) && Double.isFinite(hitDistance)
                && hitDistance >= 0.0 && hitDistance <= LETHAL_RANGE;
    }
}
