package cn.yaoguang.taczbridge.network;

/**
 * Token bucket for the TACZ payloads one connection may send.
 *
 * <p>{@link TaczPayloadPreDecoder} consumes these payloads before Paper's packet
 * limiter sees them, and every accepted payload schedules work on the player's
 * region. The budget sits far above what a real client sends (a 3000 RPM gun
 * fires 50 shots per second; aim changes are capped at 20 per second) and only
 * stops a client that floods.
 *
 * <p>Not thread-safe: one instance per connection, used on its event loop.
 */
final class PayloadRateLimiter {

    static final int TACZ_PAYLOADS_PER_SECOND = 200;
    static final int TACZ_PAYLOAD_BURST = 400;

    private final double tokensPerNano;
    private final double capacity;
    private double tokens;
    private long lastNanos;
    private boolean started;

    PayloadRateLimiter(int perSecond, int burst) {
        if (perSecond <= 0 || burst <= 0) throw new IllegalArgumentException("rate and burst must be positive");
        this.tokensPerNano = perSecond / 1_000_000_000.0;
        this.capacity = burst;
        this.tokens = burst;
    }

    static PayloadRateLimiter forTaczPayloads() {
        return new PayloadRateLimiter(TACZ_PAYLOADS_PER_SECOND, TACZ_PAYLOAD_BURST);
    }

    /** Takes one token at {@code nowNanos} ({@link System#nanoTime()}); false when empty. */
    boolean tryAcquire(long nowNanos) {
        if (started) {
            long elapsed = nowNanos - lastNanos;
            if (elapsed > 0) tokens = Math.min(capacity, tokens + elapsed * tokensPerNano);
        }
        started = true;
        lastNanos = nowNanos;
        if (tokens < 1.0) return false;
        tokens -= 1.0;
        return true;
    }
}
