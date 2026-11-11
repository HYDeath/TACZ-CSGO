package com.tacz.guns.client.bridge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmokeOverlayMathTest {
    @Test
    void edgeIsLightFogNotFullBlack() {
        float edge = SmokeOverlayMath.overlayAlpha(0.02, 1.0f);
        assertTrue(edge >= 0.10f && edge <= 0.22f, "edge=" + edge);
    }

    @Test
    void coreIsNearlyOpaque() {
        float core = SmokeOverlayMath.overlayAlpha(0.50, 1.0f);
        assertTrue(core >= 0.94f, "core=" + core);
    }

    @Test
    void lifeScalesOverlay() {
        float full = SmokeOverlayMath.overlayAlpha(0.50, 1.0f);
        float half = SmokeOverlayMath.overlayAlpha(0.50, 0.5f);
        assertEquals(full * 0.5f, half, 0.001f);
    }

    @Test
    void disksFadeInsteadOfPopping() {
        assertEquals(1.0f, SmokeOverlayMath.diskFade(0.05), 0.001f);
        float mid = SmokeOverlayMath.diskFade(0.36);
        assertTrue(mid > 0.2f && mid < 0.8f, "mid=" + mid);
        assertEquals(0.0f, SmokeOverlayMath.diskFade(0.60), 0.001f);
    }
}
