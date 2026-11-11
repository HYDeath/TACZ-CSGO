package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoFreecamPolicyTest {

    @Test
    void blackoutOnlyWhenAliveFirstPersonCameraLeavesTheBody() {
        assertTrue(CsgoFreecamPolicy.shouldBlackout(true, false, true, 4.0));
        assertFalse(CsgoFreecamPolicy.shouldBlackout(true, false, true, 0.04));
        assertFalse(CsgoFreecamPolicy.shouldBlackout(true, true, true, 100.0));
        assertFalse(CsgoFreecamPolicy.shouldBlackout(true, false, false, 100.0));
        assertFalse(CsgoFreecamPolicy.shouldBlackout(false, false, true, 100.0));
    }
}
