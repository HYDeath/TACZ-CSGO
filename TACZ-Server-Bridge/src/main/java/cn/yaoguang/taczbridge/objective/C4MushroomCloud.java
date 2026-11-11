package cn.yaoguang.taczbridge.objective;

/**
 * CS2 bomb smoke: a tall dark stem, then a wide cap with fire under the rim.
 * Keep the Fabric client copy in sync.
 */
public final class C4MushroomCloud {
    public static final int DURATION_TICKS = 56;
    private static final int CAP_START_TICK = 10;
    private static final double MAX_HEIGHT = 28.0;
    private static final double MAX_CAP_RADIUS = 14.0;
    private static final double STEM_RADIUS = 2.4;

    private C4MushroomCloud() {
    }

    public static double height(int tick) {
        double t = Math.min(1.0, Math.max(0, tick) / 32.0);
        double eased = 1.0 - (1.0 - t) * (1.0 - t);
        return MAX_HEIGHT * eased;
    }

    public static double spread(int tick) {
        return topRadius(tick);
    }

    public static boolean capVisible(int tick) {
        return tick >= CAP_START_TICK;
    }

    public static double topRadius(int tick) {
        int grown = tick - CAP_START_TICK;
        if (grown <= 0) {
            return 0.0;
        }
        double t = Math.min(1.0, grown / 24.0);
        double eased = 1.0 - (1.0 - t) * (1.0 - t);
        return MAX_CAP_RADIUS * eased;
    }

    public static double capLift() {
        return 0.0;
    }

    /** How far the dome rises above the stem before the rim curls down. */
    public static double capDome() {
        return 5.0;
    }

    public static double originLift() {
        return 0.35;
    }

    public static double shockwaveMaxRadius() {
        return 18.0;
    }

    public static int stemLayers() {
        return 14;
    }

    public static int capRings() {
        return 8;
    }

    public static double stemRadius() {
        return STEM_RADIUS;
    }

    /** Full width of the random stem box used by the light server column. */
    public static double stemCoreSpread() {
        return STEM_RADIUS * 1.4;
    }

    public static int capDiskPoints() {
        return 10;
    }

    public static boolean capIncludesCenter() {
        return true;
    }
}
