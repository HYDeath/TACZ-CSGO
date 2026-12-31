package com.tacz.guns.client.sound;

/**
 * How loud the gun of somebody else is over a distance. In a match a shot in the next house does not sound as if it was
 * here, and is still heard faintly at the other end of the map. The numbers are ours, CS2's are not in its files.
 */
final class GunHearing {
    /** From here on a shot of a match is only far away. */
    static final double NEAR = 48.0;
    private static final double FAINT = 0.15;

    private GunHearing() {}

    /** @param carries how far the server says it is heard */
    static float share(double away, int carries, boolean match) {
        if (carries <= 0) return 0.0f;
        double near = match ? Math.min(carries, NEAR) : carries;
        double left = 1.0 - Math.min(1.0, away / near);
        double loud = left * left;
        if (carries > near) loud = Math.max(loud, FAINT * (1.0 - Math.min(1.0, away / carries)));
        return (float) loud;
    }
}
