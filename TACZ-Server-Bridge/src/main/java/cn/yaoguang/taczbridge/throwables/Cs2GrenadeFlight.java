package cn.yaoguang.taczbridge.throwables;

import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy;
import org.bukkit.util.Vector;

/**
 * How a CS2 grenade is thrown and flies, in blocks and ticks. The throw velocity of
 * 750 comes from the weapon data; the rest are the values of the Source grenade code.
 */
public final class Cs2GrenadeFlight {
    private static final double UNITS_PER_SECOND = Cs2Accuracy.BLOCKS_PER_CS_UNIT / 20.0;
    /** m_flThrowVelocity of every grenade, and the share of it a full throw reaches. */
    private static final double THROW_VELOCITY = 750.0 * 0.9;
    /** An underhand throw keeps 30 %. */
    private static final double UNDERHAND = 0.3;
    /** The thrower's own movement counts a quarter more. */
    private static final double CARRIED_VELOCITY = 1.25;
    /** Gravity 800 units/s², of which a grenade feels 40 %; per tick². */
    public static final double GRAVITY = 800.0 * 0.4 * Cs2Accuracy.BLOCKS_PER_CS_UNIT / 400.0;
    public static final double ELASTICITY = 0.45;
    /** Bouncing off a player takes away most of the speed. */
    public static final double PLAYER_ELASTICITY = ELASTICITY * 0.3;
    /** Slower than 20 units/s on the ground, a grenade lies still. */
    public static final double REST_SPEED = 20.0 * UNITS_PER_SECOND;
    /**
     * How far a grenade stays off a surface: its own radius of two units. A larger gap gives it
     * so much speed on the way back down that it never comes to rest.
     */
    public static final double RADIUS = 2.0 * Cs2Accuracy.BLOCKS_PER_CS_UNIT;
    /** HE and flash go off this long after the throw, whatever they hit. */
    public static final int FUSE_TICKS = 32;
    /** A smoke opens once it lies still, but not earlier than this. */
    public static final int SMOKE_MIN_TICKS = 30;
    /** The client's speed for a left and a right click throw. */
    private static final double CLIENT_FULL = 3.5;
    private static final double CLIENT_UNDERHAND = 1.0;

    private Cs2GrenadeFlight() {}

    /** Throw strength 0 (underhand) to 1 (full) behind the speed a client sends. */
    public static double strength(double clientSpeed) {
        double value = (clientSpeed - CLIENT_UNDERHAND) / (CLIENT_FULL - CLIENT_UNDERHAND);
        return Double.isFinite(value) ? Math.max(0.0, Math.min(1.0, value)) : 0.0;
    }

    /** CS lifts the throw by ten degrees at the horizon, by nothing straight up or down. */
    public static double throwPitch(double viewPitch) {
        double pitch = Math.max(-90.0, Math.min(90.0, viewPitch));
        return -10.0 + pitch * (pitch >= 0.0 ? 100.0 : 80.0) / 90.0;
    }

    /** @param carried the thrower's own movement in blocks per tick */
    public static Vector velocity(double yaw, double viewPitch, double strength, Vector carried) {
        double pitch = Math.toRadians(throwPitch(viewPitch));
        double heading = Math.toRadians(yaw);
        double speed = THROW_VELOCITY * UNITS_PER_SECOND * (UNDERHAND + (1.0 - UNDERHAND) * strength);
        Vector forward = new Vector(-Math.sin(heading) * Math.cos(pitch), -Math.sin(pitch),
                Math.cos(heading) * Math.cos(pitch));
        return forward.multiply(speed).add(carried.clone().multiply(CARRIED_VELOCITY));
    }

    /** @param next the velocity after touching a floor */
    public static boolean comesToRest(Vector next) {
        return next.length() < REST_SPEED + GRAVITY;
    }

    /** An underhand grenade leaves the hand up to twelve units lower. */
    public static double handDrop(double strength) {
        return 12.0 * (1.0 - strength) * Cs2Accuracy.BLOCKS_PER_CS_UNIT;
    }

    /** Ours: from 40 units per second against the surface on it is heard, from 400 on as loud as it gets. */
    public static float loudness(double into) {
        double units = into / UNITS_PER_SECOND;
        return units < 40.0 ? 0.0f : (float) Math.min(1.0, 0.3 + 0.7 * (units - 40.0) / 360.0);
    }

    /** Mirrors the velocity at a surface and takes the bounce loss off; {@code normal} has length one. */
    public static Vector bounce(Vector velocity, Vector normal, double elasticity) {
        double into = velocity.dot(normal);
        if (into >= 0.0) return velocity.clone();
        return velocity.clone().subtract(normal.clone().multiply(2.0 * into)).multiply(elasticity);
    }
}
