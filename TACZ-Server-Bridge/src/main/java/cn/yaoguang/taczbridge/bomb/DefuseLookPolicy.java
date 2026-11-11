package cn.yaoguang.taczbridge.bomb;

import org.bukkit.Location;
import org.bukkit.util.Vector;

/** CS2: looking more than 90° away from the bomb (outside a 180° facing cone) breaks defuse. */
public final class DefuseLookPolicy {
    public static final double MAX_DEGREES = DefuseLookMath.MAX_DEGREES;

    private DefuseLookPolicy() {}

    public static boolean lookingAway(Location eye, Location bomb) {
        return lookingAway(eye, bomb, MAX_DEGREES);
    }

    public static boolean lookingAway(Location eye, Location bomb, double maxDegrees) {
        if (eye == null || bomb == null) return false;
        if (eye.getWorld() != null && bomb.getWorld() != null && !eye.getWorld().equals(bomb.getWorld())) return true;
        Vector look = eye.getDirection();
        return DefuseLookMath.lookingAway(eye.getX(), eye.getY(), eye.getZ(),
                look.getX(), look.getY(), look.getZ(),
                bomb.getX(), bomb.getY(), bomb.getZ(), maxDegrees);
    }
}
