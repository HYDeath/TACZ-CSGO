package cn.yaoguang.taczbridge.cs2data;

/** CS2 movement-inaccuracy curve shared by Bridge hip-fire and the Fabric client. */
public final class Cs2Accuracy {
    public static final double BLOCKS_PER_CS_UNIT = 0.0254;
    public static final double TICKS_PER_SECOND = 20.0;
    public static final double DUCK_SPEED_FRACTION = 0.34;
    public static final double FULL_INACCURACY_SPEED_FRACTION = 0.95;
    public static final double MOVEMENT_CURVE_EXPONENT = 0.25;
    public static final double SPREADSHEET_TO_ENGINE = 0.0001;
    /** Convert spreadsheet units into the TACZ cone input ShotPatternGenerator already understands. */
    public static final double SPREADSHEET_TO_TACZ_RAW = 0.1;

    private Cs2Accuracy() {}

    public static double maxSpeedBlocksPerTick(double maxSpeedCsUnits) {
        return Math.max(0.0, maxSpeedCsUnits) * BLOCKS_PER_CS_UNIT / TICKS_PER_SECOND;
    }

    public static double movementScale(double speedBlocksPerTick, double maxSpeedCsUnits) {
        double maxTick = maxSpeedBlocksPerTick(maxSpeedCsUnits);
        if (maxTick <= 1.0e-9) return 0.0;
        double lo = maxTick * DUCK_SPEED_FRACTION;
        double hi = maxTick * FULL_INACCURACY_SPEED_FRACTION;
        double t = remapClamped(speedBlocksPerTick, lo, hi, 0.0, 1.0);
        return Math.pow(t, MOVEMENT_CURVE_EXPONENT);
    }

    public static double combinedSpreadsheet(double base, double move, double scale) {
        return Math.max(0.0, base) + Math.max(0.0, move) * clamp01(scale);
    }

    public static double toTaczRaw(double spreadsheet) {
        return Math.max(0.0, spreadsheet) * SPREADSHEET_TO_TACZ_RAW;
    }

    /** CS2 engine inaccuracy: spreadsheet × 0.0001 radians, returned in degrees. */
    public static double toEngineDegrees(double spreadsheet) {
        return Math.toDegrees(Math.max(0.0, spreadsheet) * SPREADSHEET_TO_ENGINE);
    }

    public static double hipFireSpreadsheet(Cs2WeaponDefinition definition, boolean crouching,
                                            boolean secondary, double speedBlocksPerTick, boolean airborne) {
        double base = crouching ? definition.crouch(secondary) : definition.stand(secondary);
        double move = definition.move(secondary);
        if (airborne) {
            double fullMove = combinedSpreadsheet(base, move, 1.0);
            return Math.max(definition.jump(secondary), fullMove) * 2.0;
        }
        double scale = movementScale(speedBlocksPerTick, definition.maxSpeedCs(secondary));
        return combinedSpreadsheet(base, move, scale);
    }

    public static double hipFireRaw(Cs2WeaponDefinition definition, boolean crouching,
                                    boolean secondary, double speedBlocksPerTick) {
        return hipFireRaw(definition, crouching, secondary, speedBlocksPerTick, false);
    }

    public static double hipFireRaw(Cs2WeaponDefinition definition, boolean crouching,
                                    boolean secondary, double speedBlocksPerTick, boolean airborne) {
        return toTaczRaw(hipFireSpreadsheet(definition, crouching, secondary, speedBlocksPerTick, airborne));
    }

    public static double hipFireDegrees(Cs2WeaponDefinition definition, boolean crouching,
                                        boolean secondary, double speedBlocksPerTick) {
        return hipFireDegrees(definition, crouching, secondary, speedBlocksPerTick, false);
    }

    public static double hipFireDegrees(Cs2WeaponDefinition definition, boolean crouching,
                                        boolean secondary, double speedBlocksPerTick, boolean airborne) {
        return toEngineDegrees(hipFireSpreadsheet(definition, crouching, secondary, speedBlocksPerTick, airborne));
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
