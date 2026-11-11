package cn.yaoguang.csgoarena.service;

/** T-only dropped C4 compass: cardinal + block distance. */
public final class C4DropHintPolicy {
    private C4DropHintPolicy() {
    }

    public static String actionBar(double fromX, double fromZ, double toX, double toZ) {
        double dx = toX - fromX;
        double dz = toZ - fromZ;
        int blocks = (int) Math.round(Math.hypot(dx, dz));
        return "§6C4 §f" + cardinal(dx, dz) + " §e" + blocks + "格";
    }

    public static String cardinal(double dx, double dz) {
        if (!Double.isFinite(dx) || !Double.isFinite(dz) || (dx == 0.0 && dz == 0.0)) return "脚下";
        double angle = Math.toDegrees(Math.atan2(dx, -dz));
        if (angle < 0) angle += 360.0;
        if (angle < 22.5 || angle >= 337.5) return "北";
        if (angle < 67.5) return "东北";
        if (angle < 112.5) return "东";
        if (angle < 157.5) return "东南";
        if (angle < 202.5) return "南";
        if (angle < 247.5) return "西南";
        if (angle < 292.5) return "西";
        return "西北";
    }
}
