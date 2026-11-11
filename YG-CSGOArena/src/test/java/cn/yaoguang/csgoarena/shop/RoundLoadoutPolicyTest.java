package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundLoadoutPolicyTest {

    @Test
    void survivorsKeepDeadReset() {
        assertTrue(RoundLoadoutPolicy.keepEquipment(true));
        assertFalse(RoundLoadoutPolicy.keepEquipment(false));
        assertFalse(1 > 1 && RoundLoadoutPolicy.keepEquipment(true));
        assertTrue(2 > 1 && RoundLoadoutPolicy.keepEquipment(true));
        assertFalse(RoundLoadoutPolicy.keepEquipment(true, true));
        assertTrue(RoundLoadoutPolicy.keepEquipment(true, false));
    }
}
