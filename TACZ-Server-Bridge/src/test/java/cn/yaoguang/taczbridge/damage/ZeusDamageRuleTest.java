package cn.yaoguang.taczbridge.damage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZeusDamageRuleTest {
    @Test void exactBoundaryIsLethal() {
        assertTrue(ZeusDamageRule.isLethalHit("x27:zeusx27", ZeusDamageRule.LETHAL_RANGE));
        assertTrue(ZeusDamageRule.isLethalHit("X27:ZEUSX27", 0.0));
    }

    @Test void beyondBoundaryAndOtherGunsAreNotLethal() {
        assertFalse(ZeusDamageRule.isLethalHit("x27:zeusx27", Math.nextUp(ZeusDamageRule.LETHAL_RANGE)));
        assertFalse(ZeusDamageRule.isLethalHit("tacz:ak47", 1.0));
    }

    @Test void rechargeIsCountedToTheNextWholeTick() {
        assertEquals(600L, ZeusDamageRule.ticksUntil(30_000L, 0L));
        assertEquals(2L, ZeusDamageRule.ticksUntil(1_051L, 1_000L));
        assertEquals(1L, ZeusDamageRule.ticksUntil(1_000L, 5_000L));
    }
}
