package cn.yaoguang.taczbridge.cs2data;

/** Parsed v3 weapon row used by damage, spread, move speed, and fire-rate checks. */
public final class Cs2WeaponDefinition {
    public final String id;
    public final String category;
    public final String altFireKind;
    public final double baseDamage;
    public final int pellets;
    public final double headMultiplier;
    public final double chestMultiplier;
    public final double stomachMultiplier;
    public final double limbMultiplier;
    public final double rangeModifier;
    public final double rangeIntervalCsUnits;
    public final double ratioVdata;
    public final double healthDamageFactor;
    public final double cycleTimeSeconds;
    public final double rpm;
    public final double maxSpeedPrimary;
    public final double maxSpeedSecondary;
    public final Double standPrimary;
    public final Double standSecondary;
    public final Double crouchPrimary;
    public final Double crouchSecondary;
    public final Double movePrimary;
    public final Double moveSecondary;
    public final Double jumpPrimary;
    public final Double jumpSecondary;
    public final Double firePrimary;
    public final Double fireSecondary;
    public final double maxRangeCsUnits;
    /** CS2 magazine size and reserve ammo; 0 when the weapon file does not give them. */
    public int magazine;
    public int reserveAmmo;

    public Cs2WeaponDefinition(
            String id, String category, String altFireKind,
            double baseDamage, int pellets,
            double headMultiplier, double chestMultiplier, double stomachMultiplier, double limbMultiplier,
            double rangeModifier, double rangeIntervalCsUnits,
            double ratioVdata, double healthDamageFactor,
            double cycleTimeSeconds, double rpm,
            double maxSpeedPrimary, double maxSpeedSecondary,
            Double standPrimary, Double standSecondary,
            Double crouchPrimary, Double crouchSecondary,
            Double movePrimary, Double moveSecondary) {
        this(id, category, altFireKind, baseDamage, pellets,
                headMultiplier, chestMultiplier, stomachMultiplier, limbMultiplier,
                rangeModifier, rangeIntervalCsUnits, ratioVdata, healthDamageFactor,
                cycleTimeSeconds, rpm, maxSpeedPrimary, maxSpeedSecondary,
                standPrimary, standSecondary, crouchPrimary, crouchSecondary,
                movePrimary, moveSecondary, 8192.0);
    }

    public Cs2WeaponDefinition(
            String id, String category, String altFireKind,
            double baseDamage, int pellets,
            double headMultiplier, double chestMultiplier, double stomachMultiplier, double limbMultiplier,
            double rangeModifier, double rangeIntervalCsUnits,
            double ratioVdata, double healthDamageFactor,
            double cycleTimeSeconds, double rpm,
            double maxSpeedPrimary, double maxSpeedSecondary,
            Double standPrimary, Double standSecondary,
            Double crouchPrimary, Double crouchSecondary,
            Double movePrimary, Double moveSecondary,
            double maxRangeCsUnits) {
        this(id, category, altFireKind, baseDamage, pellets,
                headMultiplier, chestMultiplier, stomachMultiplier, limbMultiplier,
                rangeModifier, rangeIntervalCsUnits, ratioVdata, healthDamageFactor,
                cycleTimeSeconds, rpm, maxSpeedPrimary, maxSpeedSecondary,
                standPrimary, standSecondary, crouchPrimary, crouchSecondary,
                movePrimary, moveSecondary, null, null, maxRangeCsUnits);
    }

    public Cs2WeaponDefinition(
            String id, String category, String altFireKind,
            double baseDamage, int pellets,
            double headMultiplier, double chestMultiplier, double stomachMultiplier, double limbMultiplier,
            double rangeModifier, double rangeIntervalCsUnits,
            double ratioVdata, double healthDamageFactor,
            double cycleTimeSeconds, double rpm,
            double maxSpeedPrimary, double maxSpeedSecondary,
            Double standPrimary, Double standSecondary,
            Double crouchPrimary, Double crouchSecondary,
            Double movePrimary, Double moveSecondary,
            Double jumpPrimary, Double jumpSecondary,
            double maxRangeCsUnits) {
        this(id, category, altFireKind, baseDamage, pellets,
                headMultiplier, chestMultiplier, stomachMultiplier, limbMultiplier,
                rangeModifier, rangeIntervalCsUnits, ratioVdata, healthDamageFactor,
                cycleTimeSeconds, rpm, maxSpeedPrimary, maxSpeedSecondary,
                standPrimary, standSecondary, crouchPrimary, crouchSecondary,
                movePrimary, moveSecondary, jumpPrimary, jumpSecondary,
                null, null, maxRangeCsUnits);
    }

    public Cs2WeaponDefinition(
            String id, String category, String altFireKind,
            double baseDamage, int pellets,
            double headMultiplier, double chestMultiplier, double stomachMultiplier, double limbMultiplier,
            double rangeModifier, double rangeIntervalCsUnits,
            double ratioVdata, double healthDamageFactor,
            double cycleTimeSeconds, double rpm,
            double maxSpeedPrimary, double maxSpeedSecondary,
            Double standPrimary, Double standSecondary,
            Double crouchPrimary, Double crouchSecondary,
            Double movePrimary, Double moveSecondary,
            Double jumpPrimary, Double jumpSecondary,
            Double firePrimary, Double fireSecondary,
            double maxRangeCsUnits) {
        this.id = id;
        this.category = category == null ? "" : category;
        this.altFireKind = altFireKind == null || altFireKind.isBlank() ? "none" : altFireKind;
        this.baseDamage = baseDamage;
        this.pellets = Math.max(1, pellets);
        this.headMultiplier = headMultiplier;
        this.chestMultiplier = chestMultiplier;
        this.stomachMultiplier = stomachMultiplier;
        this.limbMultiplier = limbMultiplier;
        this.rangeModifier = rangeModifier;
        this.rangeIntervalCsUnits = rangeIntervalCsUnits <= 0 ? 500.0 : rangeIntervalCsUnits;
        this.ratioVdata = ratioVdata;
        this.healthDamageFactor = healthDamageFactor;
        this.cycleTimeSeconds = cycleTimeSeconds;
        this.rpm = rpm;
        this.maxSpeedPrimary = maxSpeedPrimary;
        this.maxSpeedSecondary = maxSpeedSecondary <= 0 ? maxSpeedPrimary : maxSpeedSecondary;
        this.standPrimary = standPrimary;
        this.standSecondary = standSecondary;
        this.crouchPrimary = crouchPrimary;
        this.crouchSecondary = crouchSecondary;
        this.movePrimary = movePrimary;
        this.moveSecondary = moveSecondary;
        this.jumpPrimary = jumpPrimary;
        this.jumpSecondary = jumpSecondary;
        this.firePrimary = firePrimary;
        this.fireSecondary = fireSecondary;
        this.maxRangeCsUnits = maxRangeCsUnits <= 0 ? 8192.0 : maxRangeCsUnits;
    }

    public double maxRangeBlocks() {
        return maxRangeCsUnits * Cs2DamagePipeline.BLOCKS_PER_CS_UNIT;
    }

    public boolean usesSecondaryWhenScoped() {
        return "scope".equals(altFireKind);
    }

    public boolean usesSecondaryWhenUnsilenced() {
        return "silencer_toggle".equals(altFireKind);
    }

    public double maxSpeedCs(boolean secondary) {
        return secondary ? maxSpeedSecondary : maxSpeedPrimary;
    }

    public double stand(boolean secondary) {
        Double value = secondary && standSecondary != null ? standSecondary : standPrimary;
        return value == null ? defaultStand() : value;
    }

    public double crouch(boolean secondary) {
        Double value = secondary && crouchSecondary != null ? crouchSecondary : crouchPrimary;
        if (value != null) return value;
        return stand(secondary);
    }

    public double move(boolean secondary) {
        Double value = secondary && moveSecondary != null ? moveSecondary : movePrimary;
        return value == null ? stand(secondary) : value;
    }

    public double jump(boolean secondary) {
        Double value = secondary && jumpSecondary != null ? jumpSecondary : jumpPrimary;
        return value == null ? move(secondary) * 1.2 : value;
    }

    public double fire(boolean secondary) {
        Double value = secondary && fireSecondary != null ? fireSecondary : firePrimary;
        return value == null ? defaultFire() : value;
    }

    private double defaultStand() {
        return switch (category.toLowerCase(java.util.Locale.ROOT)) {
            case "smg" -> 18.0;
            case "pistol" -> 12.0;
            default -> 5.0;
        };
    }

    private double defaultFire() {
        return switch (category.toLowerCase(java.util.Locale.ROOT)) {
            case "smg" -> 5.0;
            case "pistol" -> 8.0;
            case "rifle" -> 7.0;
            case "heavy", "lmg", "machinegun" -> 10.0;
            case "sniper" -> 0.0;
            case "shotgun" -> 5.0;
            default -> 8.0;
        };
    }

    public long cycleTimeMillis() {
        if (cycleTimeSeconds > 0) return Math.max(1L, Math.round(cycleTimeSeconds * 1000.0));
        if (rpm > 0) return Math.max(1L, Math.round(60_000.0 / rpm));
        return 100L;
    }
}
