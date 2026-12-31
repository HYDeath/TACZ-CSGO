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
        assertEquals(HotbarSlots.FIRE, HotbarSlots.forId("lrtactical:molotov"));
        assertEquals(HotbarSlots.FIRE, HotbarSlots.forId("lrtactical:incendiary_grenade"));
    }

    @Test
    void aGrenadeWhosePlaceIsTakenGoesToAFreeOne() {
        GrenadeKind[] lying = new GrenadeKind[9];
        lying[HotbarSlots.HE] = GrenadeKind.HE;
        lying[HotbarSlots.FLASH] = GrenadeKind.FLASH;
        lying[HotbarSlots.SMOKE] = GrenadeKind.SMOKE;
        assertEquals(HotbarSlots.FIRE, HotbarSlots.place(lying, GrenadeKind.FIRE, HotbarSlots.FIRE));
        lying[HotbarSlots.FIRE] = GrenadeKind.FIRE;
        // Full with C4 and Zeus: the flash is thrown and a decoy picked up, then the HE is thrown and a flash bought.
        lying[HotbarSlots.FLASH] = null;
        assertEquals(HotbarSlots.FLASH, HotbarSlots.place(lying, GrenadeKind.DECOY, HotbarSlots.FIRE));
        lying[HotbarSlots.FLASH] = GrenadeKind.DECOY;
        lying[HotbarSlots.HE] = null;
        assertEquals(HotbarSlots.HE, HotbarSlots.place(lying, GrenadeKind.FLASH, HotbarSlots.FLASH));
        lying[HotbarSlots.HE] = GrenadeKind.FLASH;
        assertEquals(HotbarSlots.HE, HotbarSlots.place(lying, GrenadeKind.FLASH, HotbarSlots.FLASH), "the second one lies on the first");
        assertEquals(HotbarSlots.HE, HotbarSlots.place(lying, GrenadeKind.HE, HotbarSlots.HE), "there is no fifth grenade");
    }
}
