package cn.yaoguang.taczbridge.integration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaReserveAmmoTest {

    @Test
    void pistolsAndRiflesGetTwoSpareMags() {
        assertTrue(ArenaReserveAmmo.needed("cs2guns:glock_17_gold", 20));
        assertEquals(40, ArenaReserveAmmo.spareRounds(20));
    }

    @Test
    void knivesDoNotGetReserveAmmo() {
        assertFalse(ArenaReserveAmmo.needed("cs2knife:bayonet", 1));
        assertFalse(ArenaReserveAmmo.needed("tacz:knife", 1));
        assertFalse(ArenaReserveAmmo.needed("cs2guns:empty", 0));
        assertFalse(ArenaReserveAmmo.needed("x27:zeusx27", 1));
    }

    @Test
    void spareAmmoBelongsInBackpackSlots() {
        assertTrue(ArenaReserveAmmo.isBackpackSlot(9));
        assertTrue(ArenaReserveAmmo.isBackpackSlot(35));
        assertFalse(ArenaReserveAmmo.isBackpackSlot(0));
        assertFalse(ArenaReserveAmmo.isBackpackSlot(8));
        assertFalse(ArenaReserveAmmo.isBackpackSlot(36));
    }

}
