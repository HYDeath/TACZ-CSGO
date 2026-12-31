package cn.yaoguang.taczbridge.network;

import java.util.ArrayDeque;

/**
 * From when on a player can use what they took into the hand, and what they have just put away. A thrown grenade is
 * asked for after the switch to the next weapon: both leave the client in the same moment, and the server hears of
 * the switch first.
 */
final class Draws {
    /** So long after it was put away a grenade may still be on its way. */
    static final long LATE_NANOS = 1_000_000_000L;

    private record Left(String item, boolean ready, long at) {}

    private String item = "";
    private long ready;
    private final ArrayDeque<Left> left = new ArrayDeque<>();

    /**
     * @param before what is in the hand until now, or null
     * @param next   what comes into it, or null
     * @param nanos  how long it takes until that can be used
     */
    synchronized void take(String before, String next, long nanos, long now) {
        left.removeIf(gone -> now - gone.at > LATE_NANOS);
        if (before != null && !before.equals(next)) left.addLast(new Left(before, !tooEarly(before, now), now));
        item = next == null ? "" : next;
        ready = now + Math.max(0L, nanos);
    }

    /** @param id of what is in the hand */
    synchronized boolean tooEarly(String id, long now) { return item.equals(id) && ready - now > 0L; }

    /** Whether it was in the hand until a moment ago, and long enough. */
    synchronized boolean justHeld(String id, long now) {
        for (var all = left.descendingIterator(); all.hasNext(); ) {
            Left gone = all.next();
            if (gone.item.equals(id)) return gone.ready && now - gone.at <= LATE_NANOS;
        }
        return false;
    }
}
