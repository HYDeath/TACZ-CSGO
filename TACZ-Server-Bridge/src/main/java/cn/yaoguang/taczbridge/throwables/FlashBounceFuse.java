package cn.yaoguang.taczbridge.throwables;

/**
 * CS:GO flashbangs keep a throw-time fuse in the air, but a wall bounce
 * recomputes the remaining timer so the pop happens sooner.
 */
public final class FlashBounceFuse {
    public static final long POST_BOUNCE_MILLIS = 300L;

    private FlashBounceFuse() {
    }

    public static boolean isStun(String type) {
        return "lrtactical:stun".equals(type);
    }

    public static long afterBounce(long nowMs, long currentDeadlineMs) {
        return Math.min(currentDeadlineMs, nowMs + POST_BOUNCE_MILLIS);
    }
}
