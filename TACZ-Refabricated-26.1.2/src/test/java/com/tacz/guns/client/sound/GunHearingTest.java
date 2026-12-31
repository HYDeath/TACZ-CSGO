package com.tacz.guns.client.sound;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunHearingTest {
    @Test
    void aShotIsHeardAllOverTheMapAndAlwaysQuieterFurtherAway() {
        float before = 2.0f;
        for (int away = 0; away < 160; away += 4) {
            float now = GunHearing.share(away, 160, true);
            assertTrue(now > 0.0f && now < before, away + " blocks: " + now + " after " + before);
            before = now;
        }
        assertEquals(0.0f, GunHearing.share(160, 160, true));
    }

    @Test
    void nearItIsAsLoudAsBefore() {
        assertEquals(GunHearing.share(10, 48, true), GunHearing.share(10, 160, true));
        assertEquals(GunHearing.share(25, 48, true), GunHearing.share(25, 160, true));
    }

    @Test
    void aSilencerEndsIt() {
        assertEquals(0.0f, GunHearing.share(33, 32, true));
        assertTrue(GunHearing.share(16, 32, true) < GunHearing.share(16, 160, true));
    }

    @Test
    void outsideOfAMatchTheServerSaysHowFar() {
        assertEquals(0.25f, GunHearing.share(32, 64, false));
        assertEquals(0.0f, GunHearing.share(5, 0, false));
    }
}
