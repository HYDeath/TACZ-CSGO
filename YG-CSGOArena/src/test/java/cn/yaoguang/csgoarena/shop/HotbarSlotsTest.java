package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HotbarSlotsTest {

    @Test
    void mapsCsgoLoadoutToHotbar123456() {
        assertEquals(HotbarSlots.PRIMARY, HotbarSlots.forId("cs2guns:ak47_red"));
        assertEquals(HotbarSlots.SECONDARY, HotbarSlots.forId("cs2guns:glock_17_gold"));
        assertEquals(HotbarSlots.MELEE, HotbarSlots.forId("cs2knife:t_knife"));
        assertEquals(HotbarSlots.HE, HotbarSlots.forId("lrtactical:m67"));
        assertEquals(HotbarSlots.FLASH, HotbarSlots.forId("lrtactical:flash_grenade"));
        assertEquals(HotbarSlots.SMOKE, HotbarSlots.forId("lrtactical:smoke_grenade"));
        assertEquals(HotbarSlots.C4, HotbarSlots.forId("lrtactical:c4"));
        assertEquals(HotbarSlots.DEFUSE, HotbarSlots.forId("DEFUSE_KIT"));
    }
}
