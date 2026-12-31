package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static cn.yaoguang.csgoarena.shop.LoadoutSlotPolicy.OccupancySlot.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class NextWeaponTest {
    @Test
    void thePrimaryComesUpBeforeThePistolAndTheKnife() {
        assertEquals(0, NextWeapon.slot(Map.of(0, PRIMARY, 1, SECONDARY, 2, MELEE, 4, FLASH)::get));
        assertEquals(1, NextWeapon.slot(Map.of(1, SECONDARY, 2, MELEE, 5, SMOKE)::get));
        assertEquals(2, NextWeapon.slot(Map.of(2, MELEE, 6, C4)::get));
        assertEquals(-1, NextWeapon.slot(Map.of(3, HE)::get));
    }

    @Test
    void whatIsNoWeaponStaysWhereverItLies() {
        assertEquals(1, NextWeapon.slot(Map.of(0, DEFUSE_KIT, 1, SECONDARY, 7, ZEUS)::get));
        assertEquals(3, NextWeapon.slot(Map.of(0, ZEUS, 1, SECONDARY, 3, PRIMARY)::get));
        assertEquals(-1, NextWeapon.slot(Map.of(0, DEFUSE_KIT, 7, ZEUS)::get));
    }

    @Test
    void theMatchClientIsFasterThanTheServer() {
        assertEquals(1, NextWeapon.waitTicks(false, 300));
        assertEquals(4, NextWeapon.waitTicks(true, 0));
        assertEquals(6, NextWeapon.waitTicks(true, 120));
        assertEquals(12, NextWeapon.waitTicks(true, 5_000));
    }
}
