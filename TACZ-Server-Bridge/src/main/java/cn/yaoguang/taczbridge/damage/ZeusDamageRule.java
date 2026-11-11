package cn.yaoguang.taczbridge.damage;

import java.util.Locale;

/** Exact server-authoritative range rule for the Zeus x27. */
public final class ZeusDamageRule {
    public static final String GUN_ID = "x27:zeusx27";
    public static final double LETHAL_RANGE = 2.5;

    private ZeusDamageRule() { }

    public static boolean isZeus(String gunId) {
        return gunId != null && GUN_ID.equals(gunId.toLowerCase(Locale.ROOT));
    }

    public static boolean isLethalHit(String gunId, double hitDistance) {
        return isZeus(gunId) && Double.isFinite(hitDistance)
                && hitDistance >= 0.0 && hitDistance <= LETHAL_RANGE;
    }
}
