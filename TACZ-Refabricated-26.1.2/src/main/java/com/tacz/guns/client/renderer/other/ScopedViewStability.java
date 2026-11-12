package com.tacz.guns.client.renderer.other;

/** Damp gun/camera animation once a scope is fully settled. */
public final class ScopedViewStability {
    private ScopedViewStability() {}

    public static float cameraAnimationMultiplier(float aimingProgress, float zoom) {
        float progress = Math.max(0.0f, Math.min(1.0f, aimingProgress));
        float z = Math.max(1.0f, zoom);
        return 1.0f - progress + progress / z;
    }

    public static boolean snapFov(float aimingProgress) {
        return aimingProgress >= 0.97f || aimingProgress <= 0.03f;
    }
}
