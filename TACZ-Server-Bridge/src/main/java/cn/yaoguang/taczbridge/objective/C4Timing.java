package cn.yaoguang.taczbridge.objective;

public final class C4Timing {
    private static final long MAX_INTERVAL_MS = 1_000L;
    private static final long MIN_INTERVAL_MS = 100L;
    private static final float MIN_PITCH = 1.0f;
    private static final float MAX_PITCH = 2.0f;

    private C4Timing() {
    }

    public static double fuseProgress(long remainingMillis, long fuseMillis) {
        if (fuseMillis <= 0L) return 1.0;
        return clamp(1.0 - (double) remainingMillis / fuseMillis);
    }

    public static long beepIntervalMillis(double progress) {
        double squared = square(clamp(progress));
        return Math.round(MAX_INTERVAL_MS - (MAX_INTERVAL_MS - MIN_INTERVAL_MS) * squared);
    }

    public static float beepPitch(double progress) {
        double squared = square(clamp(progress));
        return (float) (MIN_PITCH + (MAX_PITCH - MIN_PITCH) * squared);
    }

    public static float beepVolume(double audienceRadius) {
        if (!Double.isFinite(audienceRadius) || audienceRadius <= 0.0) return 1.0f;
        return (float) Math.max(1.0, audienceRadius / 16.0);
    }

    /** CS2 linear falloff: 500 damage at 0, 0 at 62 blocks. */
    public static double explosionDamage(double distance) {
        return C4ExplosionDamage.raw(distance);
    }

    /** After the 40s fuse the bomb is armed; defuse is locked for the last second. */
    public static boolean defuseLocked(long elapsedMillis, long fuseMillis) {
        return elapsedMillis >= Math.max(0L, fuseMillis);
    }

    /** Explosion VFX/damage start 1s after the fuse (about 41s). */
    public static boolean shouldExplode(long elapsedMillis, long fuseMillis) {
        return elapsedMillis >= Math.max(0L, fuseMillis) + 1_000L;
    }

    /** A kit is bought to be faster: it never makes a defuse longer, whatever the two times are set to. */
    public static int defuseTicks(boolean kit, int bareTicks, int kitTicks) {
        return Math.max(1, kit ? Math.min(kitTicks, bareTicks) : bareTicks);
    }

    /** Progress 0..1 of a plant or a defuse that takes {@code ticks} at full server speed. */
    public static double actionProgress(long elapsedNanos, int ticks) {
        return clamp(elapsedNanos / (Math.max(1, ticks) * 50_000_000.0));
    }

    private static double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static double square(double value) {
        return value * value;
    }
}
