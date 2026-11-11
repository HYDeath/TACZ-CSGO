package com.tacz.guns.client.render.scope;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoSniperScopeOverlayTest {

    @Test
    void sniperAdsHidesViewmodel() {
        assertTrue(CsgoSniperScopeOverlay.shouldHideViewmodel(true, true));
        assertFalse(CsgoSniperScopeOverlay.shouldHideViewmodel(true, false));
        assertFalse(CsgoSniperScopeOverlay.shouldHideViewmodel(false, true));
        assertFalse(CsgoSniperScopeOverlay.shouldHideViewmodel(false, false));
    }
}
