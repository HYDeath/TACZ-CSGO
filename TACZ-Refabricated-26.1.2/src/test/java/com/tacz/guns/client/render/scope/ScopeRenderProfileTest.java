package com.tacz.guns.client.render.scope;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScopeRenderProfileTest {
    @Test
    void explicitMetadataWinsOverGeometryFallback() {
        assertEquals(ScopeRenderProfile.FULLSCREEN_OVERLAY,
                ScopeRenderProfile.resolve("fullscreen-overlay", false, true, false, false, false));
    }

    @Test
    void fakeOcularGeometrySelectsFullscreenOverlayFallback() {
        assertEquals(ScopeRenderProfile.FULLSCREEN_OVERLAY,
                ScopeRenderProfile.resolve(null, true, false, true, true, true));
    }

    @Test
    void ordinaryScopeUsesOpticalFallback() {
        assertEquals(ScopeRenderProfile.OPTICAL,
                ScopeRenderProfile.resolve(null, true, false, true, true, false));
    }

    @Test
    void pureSightUsesHolographicFallbackWithoutBlackout() {
        ScopeRenderProfile profile = ScopeRenderProfile.resolve(null, false, true, false, true, false);
        assertEquals(ScopeRenderProfile.HOLOGRAPHIC, profile);
        assertFalse(profile.rendersTubeBlackout());
        assertTrue(ScopeRenderProfile.FULLSCREEN_OVERLAY.rendersTubeBlackout());
    }

    @Test
    void invalidMetadataFallsBackSafely() {
        assertEquals(ScopeRenderProfile.OPTICAL,
                ScopeRenderProfile.resolve("not-a-profile", true, false, true, true, false));
    }

    @Test
    void highZoomSnipersUseFullscreenOverlay() {
        assertEquals(ScopeRenderProfile.FULLSCREEN_OVERLAY,
                ScopeRenderProfile.resolve(null, true, false, true, true, false, 4.25f));
        assertEquals(ScopeRenderProfile.FULLSCREEN_OVERLAY,
                ScopeRenderProfile.resolve(null, true, false, true, true, false, 25.0f));
        assertEquals(ScopeRenderProfile.OPTICAL,
                ScopeRenderProfile.resolve(null, true, false, true, true, false, 2.5f));
    }
}
