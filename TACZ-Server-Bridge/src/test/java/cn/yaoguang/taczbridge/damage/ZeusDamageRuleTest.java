package cn.yaoguang.taczbridge.damage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZeusDamageRuleTest {
    @Test void exactBoundaryIsLethal() {
        assertTrue(ZeusDamageRule.isLethalHit("x27:zeusx27", 2.5));
        assertTrue(ZeusDamageRule.isLethalHit("X27:ZEUSX27", 0.0));
    }

    @Test void beyondBoundaryAndOtherGunsAreNotLethal() {
        assertFalse(ZeusDamageRule.isLethalHit("x27:zeusx27", Math.nextUp(2.5)));
        assertFalse(ZeusDamageRule.isLethalHit("tacz:ak47", 1.0));
    }
}
