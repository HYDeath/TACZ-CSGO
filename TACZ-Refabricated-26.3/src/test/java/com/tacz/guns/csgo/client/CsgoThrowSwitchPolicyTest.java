package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoThrowSwitchPolicyTest {

    @Test
    void slotOrIdChangeIsASwitch() {
        assertTrue(CsgoThrowSwitchPolicy.switchedThrowable("lrtactical:m67", 0, "lrtactical:flash_grenade", 0));
        assertTrue(CsgoThrowSwitchPolicy.switchedThrowable("lrtactical:m67", 0, "lrtactical:m67", 3));
        assertFalse(CsgoThrowSwitchPolicy.switchedThrowable("lrtactical:m67", 3, "lrtactical:m67", 3));
    }

    @Test
    void matchClickIsImmediateDebounceOnly() {
        assertEquals(100L, CsgoThrowSwitchPolicy.clickDelayMs(true, 40));
        assertEquals(2000L, CsgoThrowSwitchPolicy.clickDelayMs(false, 40));
    }
}
