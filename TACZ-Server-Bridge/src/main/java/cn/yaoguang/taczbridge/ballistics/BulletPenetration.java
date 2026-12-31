package cn.yaoguang.taczbridge.ballistics;

import cn.yaoguang.taczbridge.cs2data.Cs2Materials.Material;

/** What a CS2 bullet has left after it went through something. */
public final class BulletPenetration {
    /** Bullets do not get through anything thicker than this. */
    public static final double MAX_THICKNESS_CS = 90.0;
    /** Glass and bars fill a whole block in Minecraft but are thin in CS2. */
    private static final double PANE_THICKNESS_CS = 4.0;

    private BulletPenetration() {}

    /**
     * @param power       penetration power of the weapon (AK-47: 2)
     * @param thicknessCs way through the obstacle in CS units
     * @return the damage left, 0 when the bullet stays inside
     */
    public static double damageAfter(double damage, double power, double thicknessCs,
                                     Material entered, Material left) {
        if (!(damage > 0.0) || !(power > 0.0)) return 0.0;
        boolean pane = entered.pane();
        double thickness = pane ? Math.min(PANE_THICKNESS_CS, thicknessCs) : thicknessCs;
        if (thickness > MAX_THICKNESS_CS) return 0.0;
        double softness = pane ? entered.penetration()
                : entered.equals(left) && entered.sameMaterial() > 0.0 ? entered.sameMaterial()
                : (entered.penetration() + left.penetration()) / 2.0;
        if (!(softness > 0.0)) return 0.0;
        double resistance = 1.0 / softness;
        double lost = damage * entered.damageLost()
                + 3.0 / power * 1.25 * resistance * 3.0
                + resistance * thickness * thickness / 24.0;
        double after = damage - lost;
        return after < 1.0 ? 0.0 : after;
    }
}
