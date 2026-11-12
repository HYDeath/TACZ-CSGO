package com.tacz.guns.client.bridge;

/** Keep in sync with Bridge {@code cn.yaoguang.taczbridge.objective.C4MushroomCloud}. */
final class C4MushroomCloud {
    static final int DURATION_TICKS = 56;
    private static final int CAP_START_TICK = 10;
    private static final double MAX_HEIGHT = 28.0;
    private static final double MAX_CAP_RADIUS = 14.0;
    private static final double STEM_RADIUS = 2.4;

    private C4MushroomCloud() {
    }

    static double height(int tick) {
        double t = Math.min(1.0, Math.max(0, tick) / 32.0);
        double eased = 1.0 - (1.0 - t) * (1.0 - t);
        return MAX_HEIGHT * eased;
    }

    static double spread(int tick) {
        return topRadius(tick);
    }

    static boolean capVisible(int tick) {
        return tick >= CAP_START_TICK;
    }

    static double topRadius(int tick) {
        int grown = tick - CAP_START_TICK;
        if (grown <= 0) {
            return 0.0;
        }
        double t = Math.min(1.0, grown / 24.0);
        double eased = 1.0 - (1.0 - t) * (1.0 - t);
        return MAX_CAP_RADIUS * eased;
    }

    static double capLift() {
        return 0.0;
    }

    static double capDome() {
        return 5.0;
    }

    static double originLift() {
        return 0.35;
    }

    static double shockwaveMaxRadius() {
        return 18.0;
    }

    static int stemLayers() {
        return 14;
    }

    static int capRings() {
        return 8;
    }

    static double stemRadius() {
        return STEM_RADIUS;
    }

    static double stemCoreSpread() {
        return STEM_RADIUS * 1.4;
    }

    static int capDiskPoints() {
        return 10;
    }

    static boolean capIncludesCenter() {
        return true;
    }
}
