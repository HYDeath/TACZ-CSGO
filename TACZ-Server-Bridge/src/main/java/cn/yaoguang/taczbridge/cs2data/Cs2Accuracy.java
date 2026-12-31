package cn.yaoguang.taczbridge.cs2data;

/**
 * CS2 weapon inaccuracy.
 *
 * <p>The numbers of a weapon file are Valve's values times 1000, so one unit is
 * a thousandth of a radian (AK-47 standing: 7.01, which is the 22 m "accurate
 * range" of the buy menu). A shot leaves the barrel at a random angle and at a
 * random part of the inaccuracy; every pellet then adds its own spread.
 *
 * <p>Standing still is accurate because the speed is low, not because of a
 * skill: the counter-strafe only stops the player faster.
 */
public final class Cs2Accuracy {
    public static final double BLOCKS_PER_CS_UNIT = 0.0254;
    public static final double TICKS_PER_SECOND = 20.0;
    public static final double DUCK_SPEED_FRACTION = 0.34;
    public static final double FULL_INACCURACY_SPEED_FRACTION = 0.95;
    public static final double MOVEMENT_CURVE_EXPONENT = 0.25;
    /** One spreadsheet unit as the tangent of an angle. */
    public static final double SPREADSHEET_TO_ENGINE = 0.001;
    /** Upward speed of a CS2 jump in units per second (sv_jump_impulse). */
    public static final double JUMP_SPEED_CS = 301.99338;
    /** Falling fast is at most twice as inaccurate as the start of a jump. */
    private static final double MAX_FALL_PENALTY = 2.0;

    private Cs2Accuracy() {}

    /**
     * How the shooter moves when the shot leaves.
     *
     * @param speedFraction       horizontal speed as a share of the weapon's full running speed
     * @param verticalSpeedCs     vertical speed in units per second, up or down
     * @param secondsSinceJump    since the last jump, or infinity
     * @param secondsSinceLanding since the last landing, or infinity
     * @param landingSpeedCs      falling speed of that landing in units per second
     */
    public record Motion(boolean crouching, boolean walking, boolean onLadder, double speedFraction,
                         boolean airborne, double verticalSpeedCs, double secondsSinceJump,
                         double secondsSinceLanding, double landingSpeedCs) {
        public static Motion still(boolean crouching) {
            return ground(crouching, false, 0.0);
        }

        public static Motion ground(boolean crouching, boolean walking, double speedFraction) {
            return new Motion(crouching, walking, false, speedFraction, false, 0.0,
                    Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 0.0);
        }
    }

    /** Inaccuracy without the pellet spread, in spreadsheet units. */
    public static double inaccuracy(Cs2WeaponDefinition weapon, boolean secondary, Motion motion,
                                    double firePenalty) {
        double spread = weapon.spread(secondary);
        double stand = weapon.stand(secondary);
        double result = Math.max(0.0, (motion.crouching() ? weapon.crouch(secondary) : stand) - spread);
        result += Math.max(0.0, weapon.move(secondary) - stand)
                * movementScale(motion.speedFraction(), motion.walking());
        double recovery = weapon.recoverySeconds(motion.crouching(), 0);
        if (motion.onLadder()) {
            if (weapon.ladder != null) result += Math.max(0.0, weapon.ladder - weapon.stand(false));
        } else if (motion.airborne()) {
            result += airPenalty(weapon.jumpInitial, weapon.jumpApex, motion.verticalSpeedCs());
            result += decay(Math.max(0.0, weapon.jump(secondary) - stand), motion.secondsSinceJump(), recovery);
        } else if (weapon.land != null) {
            double hard = Math.min(MAX_FALL_PENALTY, Math.max(0.0, motion.landingSpeedCs()) / JUMP_SPEED_CS);
            result += decay(Math.max(0.0, weapon.land - weapon.stand(false)) * hard,
                    motion.secondsSinceLanding(), recovery);
        }
        return result + Math.max(0.0, firePenalty);
    }

    /**
     * Share of the moving inaccuracy: nothing up to a third of the running
     * speed, everything from 95 % on. With the walk key it grows evenly,
     * otherwise almost at once.
     */
    public static double movementScale(double speedFraction, boolean walking) {
        double scale = remapClamped(speedFraction, DUCK_SPEED_FRACTION, FULL_INACCURACY_SPEED_FRACTION, 0.0, 1.0);
        return walking ? scale : Math.pow(scale, MOVEMENT_CURVE_EXPONENT);
    }

    /**
     * The square roots make the accurate moment at the top of a jump short. Only the Desert Eagle has an inaccuracy
     * there, too; that it goes evenly from one number to the other is ours, Valve does not say.
     */
    static double airPenalty(double jumpInitial, double jumpApex, double verticalSpeedCs) {
        double top = Math.sqrt(JUMP_SPEED_CS);
        double scale = (Math.sqrt(Math.abs(verticalSpeedCs)) - top * 0.25) / (top * 0.75);
        double share = Math.max(0.0, Math.min(MAX_FALL_PENALTY, scale));
        return Math.max(0.0, jumpInitial) * share + Math.max(0.0, jumpApex) * Math.max(0.0, 1.0 - share);
    }

    /** What is left of a penalty: a tenth after each recovery time. */
    public static double decay(double penalty, double seconds, double recoverySeconds) {
        if (!(penalty > 0.0) || Double.isInfinite(seconds)) return 0.0;
        if (!(recoverySeconds > 0.0)) return 0.0;
        return penalty * Math.pow(10.0, -Math.max(0.0, seconds) / recoverySeconds);
    }

    public static double maxSpeedBlocksPerTick(double maxSpeedCsUnits) {
        return Math.max(0.0, maxSpeedCsUnits) * BLOCKS_PER_CS_UNIT / TICKS_PER_SECOND;
    }

    public static double toCsUnitsPerSecond(double blocksPerTick) {
        return blocksPerTick * TICKS_PER_SECOND / BLOCKS_PER_CS_UNIT;
    }

    public static double toEngineDegrees(double spreadsheet) {
        return Math.toDegrees(Math.atan(Math.max(0.0, spreadsheet) * SPREADSHEET_TO_ENGINE));
    }

    public static double remapClamped(double value, double inMin, double inMax, double outMin, double outMax) {
        if (!(inMax > inMin)) return value <= inMin ? outMin : outMax;
        double t = (value - inMin) / (inMax - inMin);
        return outMin + (outMax - outMin) * clamp01(t);
    }

    public static double clamp01(double value) {
        if (!Double.isFinite(value)) return 0.0;
        return Math.max(0.0, Math.min(1.0, value));
    }
}
