package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoSilencerTest {
    @Test
    void theGunStaysDownUntilTheServerHasChangedIt() {
        assertEquals(0.0f, CsgoSilencer.lowered(0L, -1L));
        assertEquals(1.0f, CsgoSilencer.lowered(1_249L, -1L));
        assertEquals(1.0f, CsgoSilencer.lowered(1_700L, -1L));
        assertEquals(0.5f, CsgoSilencer.lowered(1_400L, 125L));
        assertEquals(0.0f, CsgoSilencer.lowered(1_500L, 300L));
    }

    @Test
    void itIsOverWhenTheGunIsUpAgain() {
        assertFalse(CsgoSilencer.over(1_600L, -1L));
        assertFalse(CsgoSilencer.over(1_400L, 260L));
        assertTrue(CsgoSilencer.over(1_500L, 250L));
        assertTrue(CsgoSilencer.over(2_500L, -1L)); // refused
        assertEquals(0.0f, CsgoSilencer.lowered(2_500L, -1L));
    }
}
