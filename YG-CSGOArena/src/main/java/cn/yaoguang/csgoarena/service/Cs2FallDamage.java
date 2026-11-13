package cn.yaoguang.csgoarena.service;

/**
 * CS2 fall damage on the 100-health match scale.
 *
 * <p>CS measures the landing speed: up to 580 units/s is safe, 1024 units/s is
 * fatal, and the damage rises linearly between the two. Under CS gravity
 * (800 units/s²) that is a safe drop of about 5.3 blocks and a fatal one of
 * about 16.6 blocks, at 39.37 units per block. The height fallen is what
 * Minecraft reports, so the speed is derived from it.
 */
public final class Cs2FallDamage {
    public static final double SAFE_SPEED = 580.0;
    public static final double FATAL_SPEED = 1024.0;
    public static final double GRAVITY = 800.0;
    public static final double UNITS_PER_BLOCK = 1.0 / 0.0254;
    public static final double MAX_HP = 100.0;
    private static final double DAMAGE_PER_SPEED = MAX_HP / (FATAL_SPEED - SAFE_SPEED);

    /** Highest drop that costs nothing, in blocks (about 5.34). */
    public static final double SAFE_BLOCKS = SAFE_SPEED * SAFE_SPEED / (2.0 * GRAVITY) / UNITS_PER_BLOCK;
    /** Lowest drop that kills a full-health player, in blocks (about 16.65). */
    public static final double LETHAL_BLOCKS = FATAL_SPEED * FATAL_SPEED / (2.0 * GRAVITY) / UNITS_PER_BLOCK;

    private Cs2FallDamage() {
    }

    /** Landing speed in CS units per second after falling {@code fallBlocks}. */
    public static double landingSpeed(double fallBlocks) {
        if (!Double.isFinite(fallBlocks) || fallBlocks <= 0.0) return 0.0;
        return Math.sqrt(2.0 * GRAVITY * fallBlocks * UNITS_PER_BLOCK);
    }

    /** Health lost, on the 100-health scale. Not capped: a long fall kills whatever the health. */
    public static double applied(double fallBlocks) {
        double speed = landingSpeed(fallBlocks);
        if (speed <= SAFE_SPEED) return 0.0;
        return Math.max(1.0, Math.round((speed - SAFE_SPEED) * DAMAGE_PER_SPEED));
    }

    /** Vanilla only fires FALL above ~3 blocks; short CS drops still need a landing hook. */
    public static boolean vanillaFallEventFires(double fallBlocks) {
        return Double.isFinite(fallBlocks) && fallBlocks > 3.0;
    }
}
