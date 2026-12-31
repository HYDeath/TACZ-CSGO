package cn.yaoguang.taczbridge.movement;

/**
 * How fast a player moves over the ground, by the ticks of his own client. Each of them ends with a packet, so a stop
 * is known at once, and two packets in one tick of the server do not look like twice the speed. Of several ends in one
 * tick of the server the fastest counts: a changed client could add one without a step to look as if it stood.
 */
public final class ClientSpeed {
    private double x;
    private double z;
    private double step;
    private long last = Long.MIN_VALUE;

    /** @param tick of the server */
    public void end(double x, double z, long tick) {
        double moved = last == Long.MIN_VALUE ? 0.0 : Math.hypot(x - this.x, z - this.z);
        step = tick == last ? Math.max(step, moved) : moved;
        this.x = x;
        this.z = z;
        last = tick;
    }

    /** @return blocks per tick, or -1 when the client has said nothing for longer than {@code stale} ticks */
    public double at(long tick, long stale) {
        return last == Long.MIN_VALUE || tick - last > stale ? -1.0 : step;
    }
}
