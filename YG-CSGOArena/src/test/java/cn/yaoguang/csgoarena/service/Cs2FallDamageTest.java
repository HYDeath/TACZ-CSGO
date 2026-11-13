package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2FallDamageTest {

    @Test
    void safeAndLethalHeightsComeFromTheCsLandingSpeeds() {
        // 580 units/s is safe and 1024 units/s is fatal under 800 units/s² gravity.
        assertEquals(5.34, Cs2FallDamage.SAFE_BLOCKS, 0.01);
        assertEquals(16.65, Cs2FallDamage.LETHAL_BLOCKS, 0.01);
        assertEquals(580.0, Cs2FallDamage.landingSpeed(Cs2FallDamage.SAFE_BLOCKS), 0.001);
        assertEquals(1024.0, Cs2FallDamage.landingSpeed(Cs2FallDamage.LETHAL_BLOCKS), 0.001);
    }

    @Test
    void jumpsAndShortDropsCostNothing() {
        assertEquals(0.0, Cs2FallDamage.applied(0.0), 0.0001);
        assertEquals(0.0, Cs2FallDamage.applied(1.25), 0.0001);
        assertEquals(0.0, Cs2FallDamage.applied(4.0), 0.0001);
        assertEquals(0.0, Cs2FallDamage.applied(5.3), 0.0001);
        assertEquals(0.0, Cs2FallDamage.applied(Double.NaN), 0.0001);
        assertEquals(0.0, Cs2FallDamage.applied(-3.0), 0.0001);
    }

    @Test
    void damageGrowsWithTheLandingSpeed() {
        assertEquals(8.0, Cs2FallDamage.applied(6.0), 0.0001);
        assertEquals(29.0, Cs2FallDamage.applied(8.0), 0.0001);
        assertEquals(48.0, Cs2FallDamage.applied(10.0), 0.0001);
        assertEquals(81.0, Cs2FallDamage.applied(14.0), 0.0001);
        double previous = 0.0;
        for (double blocks = 5.5; blocks <= 16.5; blocks += 0.5) {
            double damage = Cs2FallDamage.applied(blocks);
            assertTrue(damage >= previous, "at " + blocks);
            previous = damage;
        }
    }

    @Test
    void aFallFromGreatHeightKills() {
        assertTrue(Cs2FallDamage.applied(16.0) < 100.0);
        assertTrue(Cs2FallDamage.applied(16.7) >= 100.0);
        assertTrue(Cs2FallDamage.applied(20.0) > 100.0);
        assertTrue(Cs2FallDamage.applied(40.0) > 100.0);
    }

    @Test
    void shortDropsNeedTheLandingHookBecauseVanillaStaysSilent() {
        assertFalse(Cs2FallDamage.vanillaFallEventFires(3.0));
        assertTrue(Cs2FallDamage.vanillaFallEventFires(3.1));
    }
}
