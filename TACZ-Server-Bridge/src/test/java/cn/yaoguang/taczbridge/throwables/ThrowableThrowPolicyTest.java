package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThrowableThrowPolicyTest {

    @Test
    void switchingNadeIgnoresPreviousCooldown() {
        assertTrue(ThrowableThrowPolicy.cooldownBlocks(
                "lrtactical:m67", "lrtactical:m67", 1_000L, 2_000L));
        assertFalse(ThrowableThrowPolicy.cooldownBlocks(
                "lrtactical:flash_grenade", "lrtactical:m67", 1_000L, 2_000L));
        assertFalse(ThrowableThrowPolicy.cooldownBlocks(
                "lrtactical:m67", null, 1_000L, 2_000L));
    }

    @Test
    void heldMustMatchRequestedIdAndHaveAStack() {
        assertTrue(ThrowableThrowPolicy.heldMatches("lrtactical:m67", "lrtactical:m67", 1));
        assertFalse(ThrowableThrowPolicy.heldMatches("lrtactical:m67", "lrtactical:m67", 0));
        assertFalse(ThrowableThrowPolicy.heldMatches("lrtactical:m67", "cs2guns:ak47_red", 1));
        assertFalse(ThrowableThrowPolicy.heldMatches("lrtactical:m67", null, 1));
    }

    @Test
    void throwerInAnotherWorldOnlyHearsOfTheEnd() {
        assertTrue(ThrowableThrowPolicy.showsThrower(true, true));
        assertFalse(ThrowableThrowPolicy.showsThrower(true, false));
        assertTrue(ThrowableThrowPolicy.showsThrower(false, true));
        assertTrue(ThrowableThrowPolicy.showsThrower(false, false));
    }
}
