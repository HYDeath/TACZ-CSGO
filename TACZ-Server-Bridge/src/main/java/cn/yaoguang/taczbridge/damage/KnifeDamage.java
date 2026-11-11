package cn.yaoguang.taczbridge.damage;

/** CS2-style knife numbers on the 100-HP arena scale. */
public final class KnifeDamage {
    public static final double LIGHT = 40.0;
    public static final double LIGHT_BACK = 90.0;
    public static final double HEAVY = 80.0;
    public static final double HEAVY_BACK = 200.0;

    private KnifeDamage() {
    }

    public static double arena(boolean left, boolean backstab) {
        if (left) return backstab ? LIGHT_BACK : LIGHT;
        return backstab ? HEAVY_BACK : HEAVY;
    }

    public static boolean backstab(double faceX, double faceY, double faceZ,
                                  double toX, double toY, double toZ) {
        double fx = faceX;
        double fz = faceZ;
        double tx = toX;
        double tz = toZ;
        double fl = Math.hypot(fx, fz);
        double tl = Math.hypot(tx, tz);
        if (fl < 1.0e-8 || tl < 1.0e-8) return false;
        return (fx / fl) * (tx / tl) + (fz / fl) * (tz / tl) < -0.5;
    }
}
