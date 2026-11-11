package com.tacz.guns.client.gameplay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalPlayerAimPolicyTest {

    @Test
    void reloadBlocksTheEntireAdsRequest() {
        assertTrue(LocalPlayerAim.shouldRejectAimRequest(true, true));
        assertFalse(LocalPlayerAim.shouldRejectAimRequest(true, false));
        assertFalse(LocalPlayerAim.shouldRejectAimRequest(false, true));
    }
}
