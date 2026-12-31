package cn.yaoguang.taczbridge.ballistics;

/**
 * One player's shot times. They come from the client, because the network would blur them: at ten shots
 * a second it matters whether the pause before a shot was 95 or 110 ms. But a pause also calms the gun
 * down, so a modified client must not be able to claim pauses that never happened. The clock therefore
 * follows the client only as long as it stays close to the server's own.
 */
public final class ShotClock {
    /** How far the two may be apart; a connection that stalls for a second still counts right. */
    private static final long SLACK_MS = 500L;
    /** After such a pause nothing is left of earlier shots, and the two clocks start over together. */
    private static final long LONG_PAUSE_MS = 2_000L;

    private boolean started;
    private long clientMs;
    private long serverMs;
    private long timeMs;
    private long aheadMs;

    /** @return the time of this shot in milliseconds, never earlier than that of the one before */
    public synchronized long shot(long sentMs, long receivedNanos) {
        long receivedMs = receivedNanos / 1_000_000L;
        if (!started) {
            started = true;
            timeMs = sentMs;
        } else {
            long claimed = sentMs - clientMs;
            long passed = Math.max(0L, receivedMs - serverMs);
            if (claimed < 0L) {
                // Set back: the server's time counts, and what the client was ahead stays used up.
                timeMs += passed;
            } else if (claimed >= LONG_PAUSE_MS && passed >= LONG_PAUSE_MS) {
                timeMs += passed;
                aheadMs = 0L;
            } else {
                long step = Math.min(claimed, passed + SLACK_MS - aheadMs);
                timeMs += step;
                aheadMs = Math.max(-SLACK_MS, aheadMs + step - passed);
            }
        }
        clientMs = sentMs;
        serverMs = receivedMs;
        return timeMs;
    }
}
