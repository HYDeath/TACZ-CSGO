package cn.yaoguang.taczbridge.movement;

/**
 * Where a player was a moment ago. A shooter sees everybody a little in the
 * past, so a shot is checked against the place the target had on the shooter's
 * screen (CS2 lag compensation).
 */
public final class HitboxHistory {
    /** The client draws other players about two ticks behind the last packet. */
    static final long INTERPOLATION_MS = 100L;
    /** sv_maxunlag: a worse connection gets no further help. */
    static final long MAX_PING_MS = 200L;
    private static final int SIZE = 24;
    private static final double TICK_NANOS = 50.0e6;
    /** A longer step than this is a teleport, not a movement. */
    private static final double TELEPORT = 4.0;
    /** Every movement is written down. Whoever is further than this from the last one was put there, however short the way. */
    private static final double PUT = 0.3;

    public record Position(double x, double y, double z, double height) {
        double distance(Position other) {
            return Math.sqrt((x - other.x) * (x - other.x) + (y - other.y) * (y - other.y)
                    + (z - other.z) * (z - other.z));
        }
    }

    private final Position[] positions = new Position[SIZE];
    private final long[] times = new long[SIZE];
    private int count;

    public static long rewindNanos(int pingMs) {
        return (Math.max(0L, Math.min(MAX_PING_MS, pingMs)) + INTERPOLATION_MS) * 1_000_000L;
    }

    public synchronized void add(long nanos, Position position) {
        if (count > 0 && at(count - 1).distance(position) > TELEPORT) count = 0;
        int slot = count % SIZE;
        positions[slot] = position;
        times[slot] = nanos;
        count++;
        if (count >= SIZE * 2) count -= SIZE;
    }

    /** @param now the position the server has at this moment */
    public synchronized Position at(long nanos, Position now) {
        if (count == 0 || at(count - 1).distance(now) > PUT) return now;
        int oldest = Math.max(0, count - SIZE);
        for (int i = count - 1; i >= oldest; i--) {
            if (times[i % SIZE] > nanos) continue;
            if (i == count - 1) return at(i);
            Position before = at(i);
            Position after = at(i + 1);
            // Somebody who stood still only started to move one tick before the next position.
            double moved = 1.0 - (times[(i + 1) % SIZE] - nanos) / Math.min(TICK_NANOS * 2.0,
                    Math.max(1.0, times[(i + 1) % SIZE] - times[i % SIZE]));
            double t = Math.max(0.0, Math.min(1.0, moved));
            return new Position(before.x + (after.x - before.x) * t, before.y + (after.y - before.y) * t,
                    before.z + (after.z - before.z) * t, t < 0.5 ? before.height : after.height);
        }
        return at(oldest);
    }

    private Position at(int index) { return positions[index % SIZE]; }
}
