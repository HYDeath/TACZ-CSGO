package cn.yaoguang.taczbridge.objective;

/**
 * CS-style C4 plant: at site with C4, holding attack roots the planter.
 * Walking no longer cancels the plant; only a large desync/teleport does.
 */
public final class PlantLockPolicy {
    /** Square of 4 blocks — lag compensation, not a walk-cancel radius. */
    public static final double TELEPORT_BREAK_DISTANCE_SQUARED = 16.0;

    private PlantLockPolicy() {}

    public static boolean shouldRoot(boolean atBombSite, boolean holdingC4, boolean holdingAttack) {
        return atBombSite && holdingC4 && holdingAttack;
    }

    public static boolean movementCancelsPlant(double distanceSquared) {
        return !Double.isFinite(distanceSquared) || distanceSquared > TELEPORT_BREAK_DISTANCE_SQUARED;
    }
}
