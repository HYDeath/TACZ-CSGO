package com.tacz.guns.client.bridge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2FlashDeafenPolicyTest {

    @Test
    void ducksWorldAudioButLeavesUiAndTheRing() {
        long full = 5_000_000_000L;
        assertEquals(1.0f, Cs2FlashDeafenPolicy.volumeFactor(true, true, full), 1.0e-4f);
        assertEquals(1.0f, Cs2FlashDeafenPolicy.volumeFactor(false, false, full), 1.0e-4f);
        assertEquals(Cs2FlashDeafenPolicy.MIN_VOLUME_FACTOR,
                Cs2FlashDeafenPolicy.volumeFactor(false, true, full), 1.0e-4f);
        assertFalse(Cs2FlashDeafenPolicy.worldSource("MASTER"));
        assertFalse(Cs2FlashDeafenPolicy.worldSource("UI"));
        assertTrue(Cs2FlashDeafenPolicy.worldSource("PLAYERS"));
    }

    @Test
    void ringingFadesInTheLastTwoSeconds() {
        assertEquals(1.0f, Cs2FlashDeafenPolicy.ringingVolume(3_000_000_000L), 1.0e-4f);
        assertEquals(0.5f, Cs2FlashDeafenPolicy.ringingVolume(1_000_000_000L), 0.05f);
        assertEquals(0.0f, Cs2FlashDeafenPolicy.ringingVolume(0L), 1.0e-4f);
    }
}
