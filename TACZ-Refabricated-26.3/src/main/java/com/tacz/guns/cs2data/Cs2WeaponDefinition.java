package com.tacz.guns.cs2data;

/** Parsed v3 weapon row used by damage, spread, and fire-rate checks. */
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
    public final double maxRangeCsUnits;
    /** CS2 magazine size; 0 when the weapon file does not give it. */
    public int magazine;
    /** Rounds beside the magazine. */
    public int reserve;
    /** Seconds from the switch to this weapon until it can fire. */
    public double deploySeconds;
    /** Seconds until a reload lets you fire again; for a gun loaded shell by shell, one more shell. */
    public double reloadSeconds;
    public double firstShellSeconds;
    public boolean singleShell;
    /** Whether holding the trigger keeps firing. */
    public boolean automatic;
    /** CS2 hands it out with a silencer on. */
    public boolean silenced;
    /** Seconds until a tenth of the inaccuracy from firing is left; the pattern falls back as fast. */
    public double recoverySeconds;
    /** The kicks of {@link Cs2Recoil}, for each set of numbers; null when the weapon file has none. */
    public double[] recoilPrimary;
    public double[] recoilSecondary;
    /** Null for a definition that does not come from a file. */
    public Cs2Inaccuracy inaccuracy;
    /** Rounds of one burst (Glock-18, FAMAS); 0 for guns without the mode. */
    public int burstShots;
    /** Seconds from round to round inside a burst, and from the start of one burst to the next. */
    public double burstGapSeconds;
    public double burstCycleSeconds;
    /** How many times closer each step of the scope brings things; null when the weapon file does not say. */
    public float[] zooms;
    /** Also when the file has no {@link #zooms}, as for the AWP. */
    public boolean scoped;
    /** Seconds until the first step is there, and until it is gone. */
    public double zoomInSeconds;
    public double zoomOutSeconds;
    /** The scope fills the picture; otherwise you look through the sight of the gun (AUG, SG 553). */
    public boolean hidesGunWhenZoomed;
    /** The shot takes you out of the scope until the bolt is through (AWP, SSG 08). */
    public boolean unzoomAfterShot;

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
        this.maxRangeCsUnits = maxRangeCsUnits <= 0 ? 8192.0 : maxRangeCsUnits;
    }

    public double maxRangeBlocks() {
        return maxRangeCsUnits * Cs2DamagePipeline.BLOCKS_PER_CS_UNIT;
    }

    public boolean usesSecondaryWhenScoped() {
        return "scope".equals(altFireKind);
    }

    /** The second set of numbers is the one with the silencer on; a match hands these guns out with it on. */
    public boolean usesSecondaryWhenSilenced() {
        return "silencer_toggle".equals(altFireKind);
    }

    public boolean usesSecondaryWhenUnsilenced() {
        return "silencer_toggle".equals(altFireKind);
    }

    public double maxSpeedCs(boolean secondary) {
        return secondary ? maxSpeedSecondary : maxSpeedPrimary;
    }

    public double stand(boolean secondary) {
        Double value = secondary && standSecondary != null ? standSecondary : standPrimary;
        return value == null ? 5.0 : value;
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
        return move(secondary) * 1.2;
    }

    /** How long the server takes to fill a gun that has {@code loaded} rounds in it. */
    public long reloadMillis(int loaded) {
        if (!singleShell) return Math.round(reloadSeconds * 1000.0);
        int shells = Math.max(1, magazine - loaded);
        return Math.round((firstShellSeconds + (shells - 1) * reloadSeconds) * 1000.0);
    }

    /**
     * How long an animation of a reload has to take so that it ends with the reload, or 0 for its own length.
     *
     * @param reloadSeconds how long this reload takes in all
     */
    public double reloadAnimationSeconds(String animation, double reloadSeconds) {
        if (!animation.startsWith("reload") || animation.startsWith("reload_end")) return 0.0;
        if (animation.startsWith("reload_intro")) return singleShell ? firstShellSeconds : 0.0;
        if (animation.startsWith("reload_loop")) return singleShell ? this.reloadSeconds : 0.0;
        return reloadSeconds;
    }

    /** From one pull of the trigger to the next. */
    public long cycleTimeMillis(boolean burst) {
        return burst && burstShots > 0 ? Math.round(burstCycleSeconds * 1000.0) : cycleTimeMillis();
    }

    public long cycleTimeMillis() {
        if (cycleTimeSeconds > 0) return Math.max(1L, Math.round(cycleTimeSeconds * 1000.0));
        if (rpm > 0) return Math.max(1L, Math.round(60_000.0 / rpm));
        return 100L;
    }
}
