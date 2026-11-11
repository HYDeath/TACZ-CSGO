package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2FallDamageTest {

    @Test
    void fourBlocksAreOneHeartAndSixBlocksAreTwo() {
        assertEquals(4.0, Cs2FallDamage.SAFE_BLOCKS, 0.0001);
        assertEquals(10.0, Cs2FallDamage.applied(4.0), 0.0001);
        assertEquals(20.0, Cs2FallDamage.applied(6.0), 0.0001);
    }

    @Test
    void safeHeightIsZero() {
        assertEquals(0.0, Cs2FallDamage.applied(0.0), 0.0001);
        assertEquals(0.0, Cs2FallDamage.applied(3.0), 0.0001);
        assertEquals(0.0, Cs2FallDamage.applied(3.99), 0.0001);
        assertEquals(0.0, Cs2FallDamage.applied(Double.NaN), 0.0001);
    }

    @Test
    void lethalHeightIsFullHealth() {
        assertEquals(100.0, Cs2FallDamage.applied(40.0), 0.0001);
        assertEquals(100.0, Cs2FallDamage.applied(48.0), 0.0001);
    }

    @Test
    void midHeightsRiseSteeply() {
        double balcony = Cs2FallDamage.applied(4.0);
        double twoStory = Cs2FallDamage.applied(6.0);
        double cliff = Cs2FallDamage.applied(10.0);
        assertTrue(balcony > 0.0 && balcony < twoStory);
        assertTrue(twoStory > balcony);
        assertTrue(cliff > twoStory);
        assertEquals(20.0, twoStory, 0.2);
    }

    @Test
    void shortCsDropsNeedLandingHook() {
        assertFalse(Cs2FallDamage.vanillaFallEventFires(2.4));
        assertFalse(Cs2FallDamage.vanillaFallEventFires(3.0));
        assertTrue(Cs2FallDamage.vanillaFallEventFires(3.01));
    }
}
