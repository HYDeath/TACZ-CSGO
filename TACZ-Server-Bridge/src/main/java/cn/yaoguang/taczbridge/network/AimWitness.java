package cn.yaoguang.taczbridge.network;

/**
 * Checks where a client says a shot went against the looks it sends anyway.
 *
 * <p>The game sends where a player looks once per tick. A shot leaves somewhere on the way from one look to the
 * next, so its direction has to lie near the line between two looks that follow each other. Everything is
 * compared in the order in which it was sent: a slow or stuttering connection changes nothing. Ticks are
 * counted by the packet with which a client ends each of its own.
 *
 * <p>One per connection.
 */
final class AimWitness {
    /** So many ticks of the client after a shot its look has to have come by. */
    static final int TICKS = 4;
    /** The hand does not move in a straight line: this far beside it, and further when it moved far. */
    private static final double BESIDE = 4.0;
    private static final double BESIDE_SHARE = 0.2;
    /** Ticks before the shot whose looks count, too: the shot may leave the client a moment after a look that is newer. */
    private static final int LOOKS = 3;
    private static final int CLAIMS = 32;

    /** @param off how far, in degrees, the claimed direction was from the nearest look */
    record Refuted(ShotAim claimed, ShotAim look, double off) {}

    private final ShotAim[] looks = new ShotAim[LOOKS];
    private final ShotAim[] claims = new ShotAim[CLAIMS];
    private final int[] ticksLeft = new int[CLAIMS];
    private final double[] nearest = new double[CLAIMS];
    private int count;
    private boolean ticks;
    /** Whether the player turned in this tick; the client only sends a look when they did. */
    private boolean turned;

    /** @return the claim that nothing has confirmed, or null */
    synchronized Refuted claim(ShotAim aim) {
        if (looks[0] == null || !ticks) return null;
        double off = Double.MAX_VALUE;
        for (int i = 0; i < LOOKS && looks[i] != null; i++) {
            ShotAim before = i + 1 < LOOKS && looks[i + 1] != null ? looks[i + 1] : looks[i];
            off = Math.min(off, beside(aim, before, looks[i]));
        }
        if (off <= 0.0) return null;
        Refuted dropped = count == CLAIMS ? drop(0) : null;
        claims[count] = aim;
        ticksLeft[count] = TICKS;
        nearest[count++] = off;
        return dropped;
    }

    /** Where the player looks now. */
    synchronized void look(ShotAim look) {
        turned = true;
        for (int i = count - 1; i >= 0; i--) {
            double off = looks[0] == null ? 0.0 : beside(claims[i], looks[0], look);
            if (off <= 0.0) drop(i);
            else nearest[i] = Math.min(nearest[i], off);
        }
        System.arraycopy(looks, 0, looks, 1, LOOKS - 1);
        looks[0] = look;
    }

    /** Where the player looked last, or null. */
    synchronized ShotAim latest() { return looks[0]; }

    /** The client has ended a tick. @return a claim that nothing has confirmed in time, or null */
    synchronized Refuted tick() {
        ticks = true;
        // They still look there. Without this the way they last turned would count for as long as they stand still.
        if (!turned && looks[0] != null) look(looks[0]);
        turned = false;
        for (int i = 0; i < count; i++) ticksLeft[i]--;
        // They came in this order, and at most one of them is told per tick.
        return count > 0 && ticksLeft[0] <= 0 ? drop(0) : null;
    }

    private Refuted drop(int index) {
        Refuted refuted = new Refuted(claims[index], looks[0], nearest[index]);
        count--;
        System.arraycopy(claims, index + 1, claims, index, count - index);
        System.arraycopy(ticksLeft, index + 1, ticksLeft, index, count - index);
        System.arraycopy(nearest, index + 1, nearest, index, count - index);
        return refuted;
    }

    /** @return by how many degrees the direction is too far from the way between two looks; 0 when it is near enough */
    static double beside(ShotAim aim, ShotAim from, ShotAim to) {
        double yaw = to.yaw() - from.yaw();
        double pitch = to.pitch() - from.pitch();
        double length = Math.hypot(yaw, pitch);
        // The client never wraps its angles, but the server may have turned the player.
        double wayYaw = nearestTurn(aim.yaw() - from.yaw(), yaw);
        double wayPitch = Math.clamp(aim.pitch(), -90.0, 90.0) - from.pitch();
        double along = length == 0.0 ? 0.0 : Math.clamp((wayYaw * yaw + wayPitch * pitch) / (length * length), 0.0, 1.0);
        double off = angle(aim.yaw(), Math.clamp(aim.pitch(), -90.0, 90.0), from.yaw() + along * yaw, from.pitch() + along * pitch);
        double free = BESIDE + BESIDE_SHARE * length;
        return off <= free ? 0.0 : off;
    }

    /** The same angle with as many whole turns as bring it closest to the way from 0 to {@code to}. */
    private static double nearestTurn(double angle, double to) {
        return angle - 360.0 * Math.rint((angle - to / 2.0) / 360.0);
    }

    /** The angle between two directions. */
    private static double angle(double yawA, double pitchA, double yawB, double pitchB) {
        double a = Math.toRadians(pitchA);
        double b = Math.toRadians(pitchB);
        double cos = Math.sin(a) * Math.sin(b) + Math.cos(a) * Math.cos(b) * Math.cos(Math.toRadians(yawA - yawB));
        return Math.toDegrees(Math.acos(Math.clamp(cos, -1.0, 1.0)));
    }
}
