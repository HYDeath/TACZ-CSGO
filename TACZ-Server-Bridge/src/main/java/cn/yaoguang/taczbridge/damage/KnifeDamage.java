package cn.yaoguang.taczbridge.damage;

import java.util.Locale;

/**
 * CS2 knife rules on the 100-HP arena scale.
 *
 * <p>Light (left click): 40 on the first swing, 25 on swings chained without a
 * pause, 90 from behind. Heavy (right click): 65, or 180 from behind. Kevlar
 * leaves 85% of the damage.
 */
public final class KnifeDamage {
    public static final double LIGHT = 40.0;
    public static final double LIGHT_CHAINED = 25.0;
    public static final double LIGHT_BACK = 90.0;
    public static final double HEAVY = 65.0;
    public static final double HEAVY_BACK = 180.0;
    public static final double ARMOR_FACTOR = 0.85;

    /** Milliseconds between light swings / after a heavy stab, for the CS2 knives and LR Tactical ones. */
    public static final long LIGHT_INTERVAL_MS = 500L;
    public static final long HEAVY_INTERVAL_MS = 1_000L;
    /**
     * Gun-pack knives from other packs have one attack animation, about 1.03 s long, whose
     * blade lands roughly half way through. A swing may not be restarted before its strike
     * has been seen: light waits for the strike, heavy for the whole animation.
     */
    public static final long KNIFE_GUN_LIGHT_INTERVAL_MS = 700L;
    public static final long KNIFE_GUN_HEAVY_INTERVAL_MS = 1_050L;
    /** Ticks from the click to the moment the blade lands in that animation. */
    public static final long STRIKE_DELAY_TICKS = 11L;
    /** The slashes and the stab of the CS2 packs cross the sight 0.08 to 0.12 s after the click. */
    public static final long CS2_STRIKE_DELAY_TICKS = 2L;
    /** A light swing this long after the previous one became ready counts as a first swing again. */
    public static final long FIRST_SWING_REST_MS = 400L;

    /** Heavy damage relative to light, for knives outside the 100-HP arena. */
    public static final double HEAVY_RATIO = HEAVY / LIGHT;

    /** cos(61.64 deg): CS2's backstab cone between the victim's facing and the attack direction. */
    private static final double BACKSTAB_DOT = 0.475;

    private KnifeDamage() {
    }

    public static double arena(boolean left, boolean backstab) {
        return arena(left, backstab, true, false);
    }

    public static double arena(boolean left, boolean backstab, boolean firstSwing, boolean armored) {
        double damage;
        if (left) damage = backstab ? LIGHT_BACK : firstSwing ? LIGHT : LIGHT_CHAINED;
        else damage = backstab ? HEAVY_BACK : HEAVY;
        return armored ? Math.floor(damage * ARMOR_FACTOR) : damage;
    }

    public static long intervalMillis(boolean left) {
        return left ? LIGHT_INTERVAL_MS : HEAVY_INTERVAL_MS;
    }

    public static long knifeGunIntervalMillis(String gunId, boolean left) {
        if (isCs2Knife(gunId)) return intervalMillis(left);
        return left ? KNIFE_GUN_LIGHT_INTERVAL_MS : KNIFE_GUN_HEAVY_INTERVAL_MS;
    }

    /** When the damage of a gun-pack knife swing is dealt: where its animation shows the hit. */
    public static long strikeDelayTicks(String gunId) {
        return isCs2Knife(gunId) ? CS2_STRIKE_DELAY_TICKS : STRIKE_DELAY_TICKS;
    }

    public static boolean firstSwing(long nowMs, long readyAtMs) {
        return nowMs - readyAtMs > FIRST_SWING_REST_MS;
    }

    /** {@code to*} points from the victim to the attacker. */
    public static boolean backstab(double faceX, double faceY, double faceZ,
                                  double toX, double toY, double toZ) {
        double fx = faceX;
        double fz = faceZ;
        double tx = toX;
        double tz = toZ;
        double fl = Math.hypot(fx, fz);
        double tl = Math.hypot(tx, tz);
        if (fl < 1.0e-8 || tl < 1.0e-8) return false;
        return (fx / fl) * (tx / tl) + (fz / fl) * (tz / tl) < -BACKSTAB_DOT;
    }

    /** Knives from the CS2 packs: they use the CS2 numbers everywhere, scaled to 20 HP outside matches. */
    public static boolean isCs2Knife(String knifeId) {
        if (knifeId == null) return false;
        String id = knifeId.toLowerCase(Locale.ROOT);
        return id.startsWith("cs2knife:") || id.startsWith("cs2_wt:") || id.startsWith("mcs2:");
    }

    /**
     * Gun-pack knives ({@code cs2knife:*}, {@code mcs2:ct_knife}) are TACZ "guns"
     * whose only attack is the gun melee. Same test the client uses.
     */
    public static boolean isKnifeGun(String gunId, String ammoId) {
        if (gunId == null) return false;
        String id = gunId.toLowerCase(Locale.ROOT);
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "" : id.substring(0, colon);
        String path = colon < 0 ? id : id.substring(colon + 1);
        if (namespace.contains("knife") || path.contains("knife") || path.contains("karambit")
                || path.contains("bayonet") || path.contains("dagger") || path.contains("melee")) {
            return true;
        }
        if (ammoId == null) return false;
        String ammo = ammoId.toLowerCase(Locale.ROOT);
        int ammoColon = ammo.indexOf(':');
        String ammoPath = ammoColon < 0 ? ammo : ammo.substring(ammoColon + 1);
        return ammoPath.contains("melee") || ammoPath.contains("knife") || ammoPath.contains("bayonet");
    }
}
