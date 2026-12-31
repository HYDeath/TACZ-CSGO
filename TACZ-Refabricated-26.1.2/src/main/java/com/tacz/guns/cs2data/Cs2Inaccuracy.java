package com.tacz.guns.cs2data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * How inaccurate a gun is at a moment, in thousandths of a radian: the formula and the numbers the server shoots with.
 * Here they are only for what the crosshair and the scope show. Every pair is for the first and the second set of
 * numbers (scope, silencer or burst).
 */
public final class Cs2Inaccuracy {
    /** Upward speed of a CS2 jump in units per second (sv_jump_impulse). */
    private static final double JUMP_SPEED = 301.99338;
    private static final double MOST_FALL = 2.0;

    private final double[] spread;
    private final double[] stand;
    private final double[] crouch;
    private final double[] move;
    private final double[] jump;
    private final double[] fire;
    private final double ladder;
    private final double land;
    private final double jumpInitial;
    private final double jumpApex;
    private final double[] recoveryCrouch;
    private final double[] recoveryStand;
    private final int from;
    private final int to;

    /**
     * @param speed    over the ground, as a share of the full speed with this gun
     * @param vertical up or down, in units per second
     * @param landing  the speed of the last landing, in units per second
     */
    public record Motion(boolean crouching, boolean walking, boolean onLadder, double speed, boolean airborne,
                         double vertical, double sinceJump, double sinceLanding, double landing) {
        public static final Motion STILL = new Motion(false, false, false, 0.0, false, 0.0, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 0.0);
    }

    Cs2Inaccuracy(JsonObject root) {
        JsonObject accuracy = root.has("accuracy") ? root.getAsJsonObject("accuracy") : new JsonObject();
        spread = pair(root.get("spread"), 0.0);
        stand = pair(accuracy.get("stand"), 5.0);
        crouch = pair(accuracy.get("crouch"), stand[0]);
        move = pair(accuracy.get("move"), stand[0]);
        jump = pair(accuracy.get("jump"), move[0] * 1.2);
        fire = pair(accuracy.get("fire"), 0.0);
        ladder = pair(accuracy.get("ladder"), stand[0])[0];
        land = pair(accuracy.get("land"), stand[0])[0];
        jumpInitial = number(accuracy, "jump_initial", 0.0);
        jumpApex = number(accuracy, "jump_apex", 0.0);
        double crouched = number(accuracy, "recovery_time_crouch_seconds", 0.3);
        double standing = number(accuracy, "recovery_time_stand_seconds", 0.4);
        recoveryCrouch = new double[]{crouched, number(accuracy, "recovery_time_crouch_final_seconds", crouched)};
        recoveryStand = new double[]{standing, number(accuracy, "recovery_time_stand_final_seconds", standing)};
        from = (int) number(accuracy, "recovery_transition_start_bullet", 0.0);
        to = (int) number(accuracy, "recovery_transition_end_bullet", 0.0);
    }

    private static double[] pair(JsonElement value, double fallback) {
        if (value == null || !value.isJsonObject()) return new double[]{fallback, fallback};
        double first = number(value.getAsJsonObject(), "primary", fallback);
        return new double[]{first, number(value.getAsJsonObject(), "secondary", first)};
    }

    private static double number(JsonObject object, String key, double fallback) {
        JsonElement value = object.get(key);
        return value == null || !value.isJsonPrimitive() ? fallback : value.getAsDouble();
    }

    /** @param firePenalty what the shots before have left */
    public double at(boolean secondary, Motion motion, double firePenalty) {
        int set = secondary ? 1 : 0;
        double result = Math.max(0.0, (motion.crouching() ? crouch[set] : stand[set]) - spread[set]);
        double scale = share(motion.speed(), Cs2Accuracy.DUCK_SPEED_FRACTION, Cs2Accuracy.FULL_INACCURACY_SPEED_FRACTION);
        result += Math.max(0.0, move[set] - stand[set]) * (motion.walking() ? scale : Math.pow(scale, Cs2Accuracy.MOVEMENT_CURVE_EXPONENT));
        double recovery = recovery(motion.crouching(), 0);
        if (motion.onLadder()) {
            result += Math.max(0.0, ladder - stand[0]);
        } else if (motion.airborne()) {
            double top = Math.sqrt(JUMP_SPEED);
            double rise = Math.clamp((Math.sqrt(Math.abs(motion.vertical())) - top * 0.25) / (top * 0.75), 0.0, MOST_FALL);
            result += jumpInitial * rise + jumpApex * Math.max(0.0, 1.0 - rise);
            result += decay(Math.max(0.0, jump[set] - stand[set]), motion.sinceJump(), recovery);
        } else {
            result += decay(Math.max(0.0, land - stand[0]) * Math.min(MOST_FALL, motion.landing() / JUMP_SPEED), motion.sinceLanding(), recovery);
        }
        return result + firePenalty + spread[set];
    }

    /** What one shot adds for the next. */
    public double fire(boolean secondary) { return fire[secondary ? 1 : 0]; }

    /** Seconds until a tenth is left, after so many shots in a row. */
    public double recovery(boolean crouching, int shots) {
        double[] seconds = crouching ? recoveryCrouch : recoveryStand;
        return to <= from ? seconds[0] : seconds[0] + (seconds[1] - seconds[0]) * share(shots, from, to);
    }

    public static double decay(double penalty, double seconds, double recovery) {
        return penalty <= 0.0 || recovery <= 0.0 || Double.isInfinite(seconds) ? 0.0 : penalty * Math.pow(10.0, -Math.max(0.0, seconds) / recovery);
    }

    private static double share(double value, double low, double high) { return Math.clamp((value - low) / (high - low), 0.0, 1.0); }
}
