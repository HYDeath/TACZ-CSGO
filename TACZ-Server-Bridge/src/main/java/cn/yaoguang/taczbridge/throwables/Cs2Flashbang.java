package cn.yaoguang.taczbridge.throwables;

/**
 * CS2 two-phase flash: hold (alpha locked) then linear fade. LoS is {@link FlashLineOfSight}.
 */
public final class Cs2Flashbang {
    public static final double MAX_RADIUS = 28.5;
    public static final double FACE_DOT = 0.707;
    public static final double BACK_MAX_BLOCKS = 6.0;
    /** Looking away shortens a flash to about a fifth; it never makes it disappear. */
    public static final double BACK_FACTOR = 0.2;
    public static final double K_MIN = 0.05;
    public static final double HOLD_K_MIN = 0.25;
    public static final double HOLD_MAX_SECONDS = 3.5;
    public static final double FADE_MAX_SECONDS = 2.0;
    /** LR-style deafen: distance only. Length matches CS2 face-flash window. */
    public static final double DEAF_MAX_SECONDS = 5.5;
    public static final double DEAF_MIN_SECONDS = 1.6;
    public static final Result NONE = new Result(0.0f, 0.0f, 0.0f, 0.0f);

    private Cs2Flashbang() {}

    public record Result(float holdSeconds, float fadeSeconds, float maxAlpha, float deafenSeconds) {
        public Result(float holdSeconds, float fadeSeconds, float maxAlpha) {
            this(holdSeconds, fadeSeconds, maxAlpha, 0.0f);
        }

        public boolean visual() {
            return maxAlpha >= 1.0f / 255.0f && (holdSeconds > 0.0f || fadeSeconds > 0.0f);
        }

        public boolean active() {
            return visual() || deafenSeconds >= 0.05f;
        }

        public float totalSeconds() {
            return Math.max(0.0f, holdSeconds) + Math.max(0.0f, fadeSeconds);
        }
    }

    public static double distFactor(double distance) {
        if (!Double.isFinite(distance) || distance < 0.0 || distance >= MAX_RADIUS) return 0.0;
        return Math.max(0.0, 1.0 - Math.pow(distance / MAX_RADIUS, 1.3));
    }

    public static double angleFactor(double lookDot, double distance) {
        if (!Double.isFinite(lookDot) || !Double.isFinite(distance)) return 0.0;
        double dot = Math.max(-1.0, Math.min(1.0, lookDot));
        if (dot >= 0.0 && distance <= FlashProximityPolicy.FACE_BLOCKS) {
            return 1.0;
        }
        if (dot >= 0.0 && distance <= FlashProximityPolicy.POINT_BLANK_BLOCKS) {
            double t = (distance - FlashProximityPolicy.FACE_BLOCKS)
                    / (FlashProximityPolicy.POINT_BLANK_BLOCKS - FlashProximityPolicy.FACE_BLOCKS);
            double mid = dot >= FACE_DOT ? 1.0 : 0.2 + 0.8 * (dot / FACE_DOT);
            return 1.0 * (1.0 - t) + mid * t;
        }
        if (dot >= FACE_DOT) return 1.0;
        if (dot >= 0.0) return 0.2 + 0.8 * (dot / FACE_DOT);
        double close = distance < BACK_MAX_BLOCKS ? 0.35 * (1.0 - distance / BACK_MAX_BLOCKS) : 0.0;
        return Math.max(BACK_FACTOR, close);
    }

    /**
     * Tinnitus length is distance-only, same as LR {@code calcDeafenedDuration}:
     * looking away does not stop the ring.
     */
    public static float deafenSeconds(double distance) {
        if (!Double.isFinite(distance) || distance < 0.0 || distance >= MAX_RADIUS) return 0.0f;
        return (float) (DEAF_MAX_SECONDS - (DEAF_MAX_SECONDS - DEAF_MIN_SECONDS) * (distance / MAX_RADIUS));
    }

    public static Result evaluate(double distance, double lookDot) {
        float deafen = deafenSeconds(distance);
        double k = angleFactor(lookDot, distance) * distFactor(distance);
        if (k <= K_MIN) {
            return deafen >= 0.05f ? new Result(0.0f, 0.0f, 0.0f, deafen) : NONE;
        }
        boolean back = lookDot < 0.0;
        float hold = (!back && k > HOLD_K_MIN)
                ? (float) (HOLD_MAX_SECONDS * (k - HOLD_K_MIN) / (1.0 - HOLD_K_MIN))
                : 0.0f;
        float fade = (float) (FADE_MAX_SECONDS * Math.min(1.0, k * 1.5));
        float alpha = (float) Math.min(1.0, k * 2.0);
        if (fade < 0.05f && hold <= 0.0f) {
            return deafen >= 0.05f ? new Result(0.0f, 0.0f, 0.0f, deafen) : NONE;
        }
        return new Result(hold, fade, alpha, deafen);
    }

    /** Linear two-phase overlay: lock at maxAlpha for hold, then fade to 0. */
    public static float overlayAlpha(double elapsedSeconds, Result result) {
        if (result == null || !result.active()) return 0.0f;
        return overlayAlpha(elapsedSeconds, result.holdSeconds(), result.fadeSeconds(), result.maxAlpha());
    }

    public static float overlayAlpha(double elapsedSeconds, double hold, double fade, double maxAlpha) {
        if (!Double.isFinite(elapsedSeconds) || !Double.isFinite(hold) || !Double.isFinite(fade)
                || !Double.isFinite(maxAlpha) || maxAlpha <= 0.0) {
            return 0.0f;
        }
        double locked = Math.max(0.0, hold);
        double fadeSpan = Math.max(0.0, fade);
        double peak = Math.max(0.0, Math.min(1.0, maxAlpha));
        if (elapsedSeconds <= locked) return (float) peak;
        if (fadeSpan <= 0.0) return 0.0f;
        double fadeElapsed = elapsedSeconds - locked;
        if (fadeElapsed >= fadeSpan) return 0.0f;
        return (float) (peak * (1.0 - fadeElapsed / fadeSpan));
    }
}
