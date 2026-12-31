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
    /** Pellet spread, already contained in stand / crouch / move / jump. */
    public double spreadPrimary;
    public double spreadSecondary;
    /** Totals like {@link #movePrimary}; null when the weapon file does not give them. */
    public Double ladder;
    public Double land;
    /** Air inaccuracy at the speed of a jump's start; it falls to nothing at the top of the jump. */
    public double jumpInitial;
    /** What is left of it at the top; 0 for all but the Desert Eagle. */
    public double jumpApex;
    /** Seconds until a tenth of the inaccuracy from firing or jumping is left. */
    public double recoveryCrouch = 0.3;
    public double recoveryStand = 0.4;
    public double recoveryCrouchFinal = 0.3;
    public double recoveryStandFinal = 0.4;
    public int recoveryTransitionStart;
    public int recoveryTransitionEnd;
    /** Share of the speed a player keeps when this weapon hits (AK-47: 0.4). */
    public double flinchLarge = 1.0;
    public double flinchSmall = 1.0;
    public boolean automatic = true;
    /** CS2 hands it out with a silencer on. */
    public boolean silenced;
    /** Reloading throws the rounds left in the magazine away. */
    public boolean discardMagazine;
    /** Loaded one shell after the other, and a shot stops it (Nova, XM1014, Sawed-Off). */
    public boolean singleShell;
    /** How many steps the scope has; 0 without one. */
    public int zoomLevels;
    /** The kicks of {@link Cs2Recoil}, for each set of numbers; null when the weapon file has none. */
    public double[] recoilPrimary;
    public double[] recoilSecondary;
    /** Rounds of one burst (Glock-18, FAMAS); 0 for guns without the mode. */
    public int burstShots;
    /** Seconds from round to round inside a burst, and from the start of one burst to the next. */
    public double burstGapSeconds;
    public double burstCycleSeconds;
    public double deploySeconds;
    /** Seconds from the start of a magazine reload until the gun can fire again. */
    public double reloadSeconds;
    public int killAward;
    public double penetrationPower;
    /** Walls and bodies a bullet can go through. */
    public int maxSurfaces = 4;
    public double firstShellSeconds;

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

    /** The second set of numbers is the one with the silencer on (less spread, less recoil). */
    public boolean usesSecondaryWhenSilenced() {
        return "silencer_toggle".equals(altFireKind);
    }

    /**
     * CS2 has no fire selector: holding the trigger either keeps firing or does not. Only the
     * Glock-18 and the FAMAS can be switched, to bursts.
     */
    public String matchFireMode(String wanted) {
        return burstShots > 0 && "BURST".equals(wanted) ? "BURST" : automatic ? "AUTO" : "SEMI";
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

    public double spread(boolean secondary) {
        return secondary ? spreadSecondary : spreadPrimary;
    }

    /** Recovery time after {@code shots} shots in a row. */
    public double recoverySeconds(boolean crouching, int shots) {
        double first = crouching ? recoveryCrouch : recoveryStand;
        double last = crouching ? recoveryCrouchFinal : recoveryStandFinal;
        if (recoveryTransitionEnd <= recoveryTransitionStart) return first;
        return Cs2Accuracy.remapClamped(shots, recoveryTransitionStart, recoveryTransitionEnd, first, last);
    }

    public long cycleTimeMillis() {
        if (cycleTimeSeconds > 0) return Math.max(1L, Math.round(cycleTimeSeconds * 1000.0));
        if (rpm > 0) return Math.max(1L, Math.round(60_000.0 / rpm));
        return 100L;
    }
}
