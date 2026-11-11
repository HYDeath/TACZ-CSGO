package com.tacz.guns.client.bridge;

/** Match-smoke occupancy → overlay / disk fade. No Minecraft types so tests stay lightweight. */
public final class SmokeOverlayMath {
    public static final double EDGE_ALPHA = 0.12;
    public static final double CORE_ALPHA = 0.99;
    public static final double CORE_OCCUPANCY = 0.35;
    public static final double DISK_FADE_START = 0.18;
    public static final double DISK_FADE_END = 0.55;

    private SmokeOverlayMath() {}

    public static float overlayAlpha(double occupancy, float life) {
        if (occupancy <= 0.0 || life <= 0.0f) return 0.0f;
        double t = clamp(occupancy / CORE_OCCUPANCY, 0.0, 1.0);
        double smooth = t * t * (3.0 - 2.0 * t);
        float deep = (float) (EDGE_ALPHA + (CORE_ALPHA - EDGE_ALPHA) * smooth);
        return Math.min(0.998f, deep * life);
    }

    public static float diskFade(double occupancy) {
        if (occupancy >= DISK_FADE_END) return 0.0f;
        if (occupancy <= DISK_FADE_START) return 1.0f;
        double t = (occupancy - DISK_FADE_START) / (DISK_FADE_END - DISK_FADE_START);
        return (float) (1.0 - t);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
