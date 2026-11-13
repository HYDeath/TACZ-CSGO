package cn.yaoguang.taczbridge.damage;

/**
 * Which body part a bullet hits.
 *
 * <p>Hit detection uses a box inflated around the target so near misses still
 * register. The point where the ray enters that inflated box is up to half a
 * block in front of the body, so for a shot angled down it is higher than
 * where the bullet meets the body (a stomach shot read as chest, a chest shot
 * from above as head). The body part is therefore taken from the height at
 * which the ray crosses the target's vertical axis.
 */
public final class HitZones {
    /** Fractions of the target's height, from the feet up. */
    public static final double HEAD_FROM = 0.83;
    public static final double CHEST_FROM = 0.60;
    public static final double STOMACH_FROM = 0.45;

    private HitZones() {}

    public static GunDamageResolver.HitZone byHeightFraction(double fraction) {
        if (fraction >= HEAD_FROM) return GunDamageResolver.HitZone.HEAD;
        if (fraction >= CHEST_FROM) return GunDamageResolver.HitZone.CHEST;
        if (fraction >= STOMACH_FROM) return GunDamageResolver.HitZone.STOMACH;
        return GunDamageResolver.HitZone.LIMB;
    }

    /**
     * @param fallbackY height of the hit reported by the ray trace, used when the
     *                  shot is (almost) straight up or down
     */
    public static GunDamageResolver.HitZone resolve(double eyeX, double eyeY, double eyeZ,
                                                    double dirX, double dirY, double dirZ,
                                                    double feetX, double feetY, double feetZ,
                                                    double height, double fallbackY) {
        if (!(height > 0.0001)) return GunDamageResolver.HitZone.CHEST;
        double y = fallbackY;
        double horizontalSq = dirX * dirX + dirZ * dirZ;
        if (horizontalSq > 1.0e-6) {
            double along = ((feetX - eyeX) * dirX + (feetZ - eyeZ) * dirZ) / horizontalSq;
            if (along > 0.0) y = eyeY + dirY * along;
        }
        double fraction = Math.max(0.0, Math.min(1.0, (y - feetY) / height));
        return byHeightFraction(fraction);
    }
}
