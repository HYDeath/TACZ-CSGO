package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeathDropPolicyTest {

    @Test
    void deathDropsPrimaryThrowablesAndDefuseKit() {
        assertTrue(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.PRIMARY));
        assertTrue(DeathDropPolicy.shouldDrop("throwable", LoadoutSlot.GRENADE));
        assertTrue(DeathDropPolicy.shouldDrop("throwable", LoadoutSlot.UTILITY));
        assertTrue(DeathDropPolicy.shouldDrop("defuse", LoadoutSlot.UTILITY));
        assertFalse(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.SECONDARY));
        assertFalse(DeathDropPolicy.shouldDrop("melee", LoadoutSlot.MELEE));
        assertFalse(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.MELEE));
        assertFalse(DeathDropPolicy.shouldDrop(null, LoadoutSlot.PRIMARY));
    }
}
