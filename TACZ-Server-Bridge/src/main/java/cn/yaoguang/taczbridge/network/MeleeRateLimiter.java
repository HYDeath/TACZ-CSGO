package cn.yaoguang.taczbridge.network;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side knife swing rate.
 *
 * <p>A client holding the attack button sends one swing per interval. Network
 * jitter makes some of those arrive a little early; rejecting them drops a
 * swing the player saw, which reads as an uneven attack speed. A swing up to
 * {@link #JITTER_MS} early is therefore accepted, and a late one moves the
 * schedule by at most the same amount. The next slot is counted from the
 * schedule, not the arrival time, so apart from one early swing after a pause
 * the rate can never exceed one swing per interval.
 */
public final class MeleeRateLimiter {
    public static final long JITTER_MS = 120L;

    public record Swing(boolean accepted, long previousReadyAt) {}

    private final Map<UUID, Long> readyAt = new ConcurrentHashMap<>();

    public Swing tryAcquire(UUID playerId, long nowMs, long intervalMs) {
        long previous = readyAt.getOrDefault(playerId, 0L);
        if (nowMs < previous - JITTER_MS) return new Swing(false, previous);
        readyAt.put(playerId, Math.max(nowMs - JITTER_MS, previous) + Math.max(0L, intervalMs));
        return new Swing(true, previous);
    }

    public void clear(UUID playerId) {
        readyAt.remove(playerId);
    }
}
