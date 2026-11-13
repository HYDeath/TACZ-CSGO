package cn.yaoguang.taczbridge.throwables;

/** Pure segment/sphere geometry used by server-authoritative smoke visibility. */
public final class SmokeGeometry {
    private static final double MIN_OCCLUDED_LENGTH = 2.5;

    private SmokeGeometry() { }

    public static boolean blocksView(double ax, double ay, double az,
                                     double bx, double by, double bz,
                                     double cx, double cy, double cz, double radius) {
        if (!(radius > 0.0) || !Double.isFinite(radius)) return false;
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        double fx = ax - cx, fy = ay - cy, fz = az - cz;
        double a = dx * dx + dy * dy + dz * dz;
        if (a < 1.0e-9) return occupancy(ax, ay, az, cx, cy, cz, radius) > 0.0;
        double b = 2.0 * (fx * dx + fy * dy + fz * dz);
        double c = fx * fx + fy * fy + fz * fz - radius * radius;
        double discriminant = b * b - 4.0 * a * c;
        if (discriminant < 0.0) return false;
        double root = Math.sqrt(discriminant);
        double t0 = Math.max(0.0, (-b - root) / (2.0 * a));
        double t1 = Math.min(1.0, (-b + root) / (2.0 * a));
        return t1 >= t0 && (t1 - t0) * Math.sqrt(a) >= MIN_OCCLUDED_LENGTH;
    }

    /** An explosion disperses a smoke when it goes off inside it or within a block of its surface. */
    public static boolean blastDisperses(double bx, double by, double bz,
                                         double cx, double cy, double cz, double radius) {
        if (!(radius > 0.0) || !Double.isFinite(radius)) return false;
        double dx = bx - cx, dy = by - cy, dz = bz - cz;
        double reach = radius + 1.0;
        return dx * dx + dy * dy + dz * dz <= reach * reach;
    }

    /** 1 at the center, 0 on/outside the surface. */
    public static double occupancy(double x, double y, double z,
                                   double cx, double cy, double cz, double radius) {
        if (!(radius > 0.0) || !Double.isFinite(radius)) return 0.0;
        double dx = x - cx, dy = y - cy, dz = z - cz;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance >= radius) return 0.0;
        return 1.0 - distance / radius;
    }
}
