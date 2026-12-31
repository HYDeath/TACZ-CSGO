package cn.yaoguang.csgoarena.service;

/**
 * When a client is told again whose eyes it looks through. A client forgets that whenever the watched
 * one is sent anew, and telling it can make the server send them anew: at most once in a second, and
 * not for ever.
 */
final class CameraRetell {
    static final long PAUSE_MS = 1_000L;
    static final int IN_A_ROW = 5;

    private long last = Long.MIN_VALUE / 2;
    private int row;
    private boolean waiting;

    /** @return 0 now, more than 0 after so many milliseconds, less than 0 not at all */
    synchronized long ask(long now) {
        long since = now - last;
        if (since >= 3L * PAUSE_MS) row = 0;
        if (since >= PAUSE_MS) return 0L;
        if (waiting || row >= IN_A_ROW) return -1L;
        waiting = true;
        return PAUSE_MS - since;
    }

    synchronized void told(long now) {
        last = now;
        row++;
        waiting = false;
    }

    /** The one who waited looks through somebody else by now. */
    synchronized void dropped() {
        waiting = false;
    }
}
