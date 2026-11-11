package cn.yaoguang.csgoarena.service;

/**
 * CSGO arena fall damage on the 100-health scale.
 *
 * <p>The arena intentionally uses a simple four-block step: a fall must be
 * higher than three blocks, four blocks costs one visible CS2 heart (10 HP),
 * and six blocks costs two hearts. This avoids vanilla's one-health-point
 * per block curve, which feels far too weak on the 100 HP scale.
 */
public final class Cs2FallDamage {
    public static final double SAFE_BLOCKS = 4.0;
    public static final double HEART_BLOCKS = 4.0;
    public static final double HEART_HP = 10.0;
    public static final double LETHAL_BLOCKS = 40.0;
    public static final double MAX_HP = 100.0;

    private Cs2FallDamage() {
    }

    public static double hearts(double fallBlocks) {
        if (!Double.isFinite(fallBlocks) || fallBlocks < SAFE_BLOCKS) return 0.0;
        if (fallBlocks >= LETHAL_BLOCKS) return MAX_HP;
        return Math.min(MAX_HP, Math.ceil(fallBlocks / HEART_BLOCKS) * HEART_HP);
    }

    public static double applied(double fallBlocks) {
        return Math.round(hearts(fallBlocks) * 10.0) / 10.0;
    }

    /** Vanilla only fires FALL above ~3 blocks; short CS drops still need a landing hook. */
    public static boolean vanillaFallEventFires(double fallBlocks) {
        return Double.isFinite(fallBlocks) && fallBlocks > 3.0;
    }
}
