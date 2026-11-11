package com.tacz.guns.client.renderer.other;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScopedViewStabilityTest {
    @Test
    void hipFireKeepsFullCameraAnimation() {
        assertEquals(1.0f, ScopedViewStability.cameraAnimationMultiplier(0.0f, 25.0f), 0.0001f);
    }

    @Test
    void highZoomAdsAlmostKillsCameraAnimation() {
        assertEquals(0.04f, ScopedViewStability.cameraAnimationMultiplier(1.0f, 25.0f), 0.0001f);
    }

    @Test
    void settledAdsSnapsFov() {
        assertTrue(ScopedViewStability.snapFov(1.0f));
        assertTrue(ScopedViewStability.snapFov(0.0f));
    }
}
