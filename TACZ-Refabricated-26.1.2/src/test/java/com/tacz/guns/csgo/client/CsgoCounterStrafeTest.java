package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoCounterStrafeTest {
    @Test
    void oppositeTapWhileSlidingStartsBrake() {
        assertTrue(CsgoCounterStrafe.shouldBrake(-1.0f, 1.0f, 0));
        assertTrue(CsgoCounterStrafe.shouldBrake(1.0f, -1.0f, 2));
        assertTrue(CsgoCounterStrafe.shouldZero(-1.0f, 1.0f, 0));
    }

    @Test
    void releasingWithoutOppositeKeepsVanillaFriction() {
        assertFalse(CsgoCounterStrafe.shouldBrake(0.0f, 1.0f, 0));
        assertFalse(CsgoCounterStrafe.shouldBrake(1.0f, 0.0f, 0));
    }

    @Test
    void lateOppositePressIsNotACounterStrafe() {
        assertFalse(CsgoCounterStrafe.shouldBrake(-1.0f, 1.0f, CsgoCounterStrafe.WINDOW_TICKS + 1));
    }

    @Test
    void sameDirectionDoesNotBrake() {
        assertFalse(CsgoCounterStrafe.shouldBrake(1.0f, 1.0f, 0));
    }

    @Test
    void reverseBrakeReachesThresholdInThreeTicks() {
        double value = 0.22;
        value = CsgoCounterStrafe.brakeComponent(value);
        value = CsgoCounterStrafe.brakeComponent(value);
        value = CsgoCounterStrafe.brakeComponent(value);
        assertEquals(0.0, value, 0.0001);
        assertTrue(CsgoCounterStrafe.brakeComponent(0.22) > 0.05);
        assertTrue(CsgoCounterStrafe.brakeComponent(0.22) < 0.12);
    }
}
