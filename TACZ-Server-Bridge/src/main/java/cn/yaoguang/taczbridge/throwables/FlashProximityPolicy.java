package cn.yaoguang.taczbridge.throwables;

/**
 * Close flashes sit on the chest, crown, or in a wall the victim is hugging.
 * The raw eye→grenade vector is then almost vertical, so a 3D look-dot
 * treats a face pop as "not looking". Personal-space pops (feet / skull)
 * are always a face flash; a short walk after the 300ms bounce still counts.
 */
public final class FlashProximityPolicy {
    /** Full-face treatment while the pop is in the front hemisphere. */
    public static final double FACE_BLOCKS = 2.0;
    /** Still use flattened look instead of the 3D vertical vector. */
    public static final double POINT_BLANK_BLOCKS = 4.0;
    /** Grenade in the victim's space: apply even if the first voxel is solid. */
    public static final double BODY_CONTACT_BLOCKS = 1.5;
    /** Player half-width 0.3 plus a short walk after the 300ms bounce pop. */
    public static final double PERSONAL_HORIZ_BLOCKS = 1.45;
    /** Standing eye height 1.62 plus a nade sitting in the floor voxel. */
    public static final double PERSONAL_BELOW_EYES = 2.05;
    /** Nade on the crown after a skull bounce. */
    public static final double PERSONAL_ABOVE_EYES = 0.85;
    /** Same XZ column as the eyes counts as on the face. */
    public static final double COLUMN_BLOCKS = 0.45;

    private FlashProximityPolicy() {
    }

    /**
     * Feet, crown, and a nade you just walked off. You cannot look away
     * from a pop inside your own hitbox the way CSGO treats those pops.
     */
    public static boolean inPersonalSpace(double eyeX, double eyeY, double eyeZ,
                                          double flashX, double flashY, double flashZ) {
        if (!Double.isFinite(eyeX) || !Double.isFinite(eyeY) || !Double.isFinite(eyeZ)
                || !Double.isFinite(flashX) || !Double.isFinite(flashY) || !Double.isFinite(flashZ)) {
            return false;
        }
        double dx = flashX - eyeX;
        double dy = flashY - eyeY;
        double dz = flashZ - eyeZ;
        return dx * dx + dz * dz <= PERSONAL_HORIZ_BLOCKS * PERSONAL_HORIZ_BLOCKS
                && dy >= -PERSONAL_BELOW_EYES
                && dy <= PERSONAL_ABOVE_EYES;
    }

    public static double lookDot(double eyeX, double eyeY, double eyeZ,
                                 double lookX, double lookY, double lookZ,
                                 double flashX, double flashY, double flashZ) {
        if (inPersonalSpace(eyeX, eyeY, eyeZ, flashX, flashY, flashZ)) {
            return 1.0;
        }
        double dx = flashX - eyeX;
        double dy = flashY - eyeY;
        double dz = flashZ - eyeZ;
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq <= 1.0e-8) {
            return 1.0;
        }
        double lookLenSq = lookX * lookX + lookY * lookY + lookZ * lookZ;
        if (lookLenSq <= 1.0e-8) {
            return 1.0;
        }
        double dist = Math.sqrt(distSq);
        double lookLen = Math.sqrt(lookLenSq);
        double dot3 = (dx * lookX + dy * lookY + dz * lookZ) / (dist * lookLen);
        if (dist > POINT_BLANK_BLOCKS) {
            return clampDot(dot3);
        }
        double horizSq = dx * dx + dz * dz;
        if (horizSq <= COLUMN_BLOCKS * COLUMN_BLOCKS) {
            return 1.0;
        }
        double lookHorizSq = lookX * lookX + lookZ * lookZ;
        if (lookHorizSq <= 1.0e-8) {
            return 1.0;
        }
        double dotH = (dx * lookX + dz * lookZ) / (Math.sqrt(horizSq) * Math.sqrt(lookHorizSq));
        return clampDot(Math.max(dot3, dotH));
    }

    public static boolean shouldApply(double distance, boolean lineOfSight) {
        if (!Double.isFinite(distance) || distance < 0.0 || distance >= Cs2Flashbang.MAX_RADIUS) {
            return false;
        }
        return lineOfSight || distance <= BODY_CONTACT_BLOCKS;
    }

    public static boolean shouldApply(double distance, boolean lineOfSight,
                                      double eyeX, double eyeY, double eyeZ,
                                      double flashX, double flashY, double flashZ) {
        if (!Double.isFinite(distance) || distance < 0.0 || distance >= Cs2Flashbang.MAX_RADIUS) {
            return false;
        }
        return lineOfSight || inPersonalSpace(eyeX, eyeY, eyeZ, flashX, flashY, flashZ);
    }

    static double clampDot(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(-1.0, Math.min(1.0, value));
    }
}
