package cn.yaoguang.taczbridge.ballistics;

/**
 * Legacy authored hip-fire lerp for survival and unmapped guns (vvip/CF/YAML).
 * Arena-managed mapped CS2 weapons use {@link cn.yaoguang.taczbridge.cs2data.Cs2Accuracy} instead.
 */
public final class HipFireInaccuracy {
    public static final double STAND_SPEED = 0.02;
    public static final double MOVE_SPEED = 0.16;

    private HipFireInaccuracy() {}

    public static double lerp(double stand, double move, double horizontalSpeed) {
        if (!Double.isFinite(horizontalSpeed) || horizontalSpeed <= STAND_SPEED) return stand;
        if (horizontalSpeed >= MOVE_SPEED) return move;
        double t = (horizontalSpeed - STAND_SPEED) / (MOVE_SPEED - STAND_SPEED);
        return stand + (move - stand) * t;
    }

    public static double peak(double... samples) {
        double max = 0.0;
        if (samples == null) return 0.0;
        for (double sample : samples) {
            if (Double.isFinite(sample) && sample > max) max = sample;
        }
        return max;
    }
}
