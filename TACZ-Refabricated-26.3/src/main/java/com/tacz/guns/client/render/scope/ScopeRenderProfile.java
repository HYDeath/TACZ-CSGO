package com.tacz.guns.client.render.scope;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Selects the rendering contract for an attachment independently of reticle illumination.
 * Explicit display metadata wins; model structure is only a compatibility fallback.
 */
public enum ScopeRenderProfile {
    OPTICAL,
    FULLSCREEN_OVERLAY,
    HOLOGRAPHIC;

    /** High-zoom sniper tubes use the AWP-style overlay; optical aperture goes black. */
    public static final float HIGH_ZOOM_OVERLAY = 4.0f;

    public static ScopeRenderProfile resolve(@Nullable String explicit,
                                             boolean scope,
                                             boolean sight,
                                             boolean hasScopeView,
                                             boolean hasOcular,
                                             boolean hasFullscreenBlackoutMarker) {
        return resolve(explicit, scope, sight, hasScopeView, hasOcular, hasFullscreenBlackoutMarker, 0.0f);
    }

    public static ScopeRenderProfile resolve(@Nullable String explicit,
                                             boolean scope,
                                             boolean sight,
                                             boolean hasScopeView,
                                             boolean hasOcular,
                                             boolean hasFullscreenBlackoutMarker,
                                             float maxZoom) {
        ScopeRenderProfile configured = parse(explicit);
        if (configured != null) {
            return configured;
        }
        if (sight && !scope) {
            return HOLOGRAPHIC;
        }
        if (hasFullscreenBlackoutMarker || (scope && maxZoom >= HIGH_ZOOM_OVERLAY)) {
            return FULLSCREEN_OVERLAY;
        }
        if (scope || hasScopeView || hasOcular) {
            return OPTICAL;
        }
        return HOLOGRAPHIC;
    }

    public static float maxZoom(@Nullable float[] zoom) {
        if (zoom == null || zoom.length == 0) {
            return 0.0f;
        }
        float max = 0.0f;
        for (float value : zoom) {
            if (value > max) {
                max = value;
            }
        }
        return max;
    }

    @Nullable
    public static ScopeRenderProfile parse(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().replace('-', '_').toUpperCase(Locale.ROOT);
        try {
            return valueOf(normalized);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public boolean rendersTubeBlackout() {
        return this == FULLSCREEN_OVERLAY;
    }
}
