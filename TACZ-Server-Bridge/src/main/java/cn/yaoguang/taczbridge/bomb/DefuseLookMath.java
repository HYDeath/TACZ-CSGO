package cn.yaoguang.taczbridge.bomb;

/** Pure CS2 facing-cone math. Bukkit types stay out so unit tests can load this class. */
public final class DefuseLookMath {
    public static final double MAX_DEGREES = 90.0;

    private DefuseLookMath() {}

    public static boolean lookingAway(
            double eyeX, double eyeY, double eyeZ,
            double lookX, double lookY, double lookZ,
            double bombX, double bombY, double bombZ,
            double maxDegrees) {
        double dx = bombX - eyeX;
        double dy = bombY - eyeY;
        double dz = bombZ - eyeZ;
        double lookLen = Math.sqrt(lookX * lookX + lookY * lookY + lookZ * lookZ);
        double toLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (lookLen < 1.0e-8 || toLen < 1.0e-8) return false;
        double dot = (lookX * dx + lookY * dy + lookZ * dz) / (lookLen * toLen);
        return dot < Math.cos(Math.toRadians(maxDegrees));
    }
}
