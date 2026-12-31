package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadoutSlotPolicyTest {

    @Test
    void classifiesCsgoKitIdentities() {
        assertEquals(LoadoutSlotPolicy.OccupancySlot.PRIMARY, LoadoutSlotPolicy.classify("cs2guns:ak47_red"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.PRIMARY, LoadoutSlotPolicy.classify("cs2_wt:mac10"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.SECONDARY, LoadoutSlotPolicy.classify("cs2guns:glock_17_gold"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.MELEE, LoadoutSlotPolicy.classify("cs2knife:t_knife"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.HE, LoadoutSlotPolicy.classify("lrtactical:m67"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.FLASH, LoadoutSlotPolicy.classify("lrtactical:flash_grenade"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.SMOKE, LoadoutSlotPolicy.classify("lrtactical:smoke_grenade"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.C4, LoadoutSlotPolicy.classify("lrtactical:c4"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.DEFUSE_KIT, LoadoutSlotPolicy.classify("DEFUSE_KIT"));
        assertNull(LoadoutSlotPolicy.classify("KEVLAR"));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.HE,
                LoadoutSlotPolicy.classify(null, "throwable", false));
        assertEquals(LoadoutSlotPolicy.OccupancySlot.DEFUSE_KIT,
                LoadoutSlotPolicy.classify(null, null, true));
    }

    @Test
    void canPickEmptySlots() {
        assertTrue(LoadoutSlotPolicy.canPick(List.of(), "cs2guns:ak47_red"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of(), "cs2guns:glock_17_gold"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of(), "cs2knife:t_knife"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of(), "lrtactical:m67"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of(), "lrtactical:c4"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of(), "DEFUSE_KIT"));
    }

    @Test
    void oneItemPerSlotBlocksWorldPickup() {
        assertFalse(LoadoutSlotPolicy.canPick(List.of("cs2guns:ak47_red"), "cs2guns:m4a1"));
        assertFalse(LoadoutSlotPolicy.canPick(List.of("cs2guns:glock_17_gold"), "cs2guns:usp_naodong"));
        assertFalse(LoadoutSlotPolicy.canPick(List.of("cs2knife:t_knife"), "cs2knife:karambit"));
        assertFalse(LoadoutSlotPolicy.canPick(List.of("DEFUSE_KIT"), "DEFUSE_KIT"));
    }

    @Test
    void eachNadeKindIsIndependentAndC4DoesNotBlockThem() {
        assertTrue(LoadoutSlotPolicy.canPick(List.of("lrtactical:m67"), "lrtactical:flash_grenade"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("lrtactical:flash_grenade"), "lrtactical:smoke_grenade"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("lrtactical:m67"), "lrtactical:c4"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("lrtactical:c4"), "lrtactical:m67"));
        assertFalse(LoadoutSlotPolicy.canPick(List.of("lrtactical:m67"), "lrtactical:m67"));
        assertFalse(LoadoutSlotPolicy.canPick(List.of("lrtactical:flash_grenade"), "lrtactical:flash_grenade"));
        assertFalse(LoadoutSlotPolicy.canPick(List.of("lrtactical:c4"), "lrtactical:c4"));
    }

    @Test
    void emptySlotStillAllowsADifferentCategory() {
        assertTrue(LoadoutSlotPolicy.canPick(List.of("cs2guns:ak47_red"), "lrtactical:m67"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("lrtactical:m67"), "cs2guns:ak47_red"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("cs2guns:glock_17_gold"), "cs2guns:ak47_red"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("cs2knife:t_knife", "DEFUSE_KIT"), "cs2guns:ak47_red"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("cs2guns:ak47_red"), "cs2guns:glock_17_gold"));
    }

    @Test
    void droppingTheHeldItemFreesTheSlot() {
        assertTrue(LoadoutSlotPolicy.canPick(List.of("cs2guns:ak47_red"), "lrtactical:m67"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of(), "lrtactical:flash_grenade"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("lrtactical:m67"), "lrtactical:flash_grenade"));
    }

    @Test
    void unknownIncomingIsNotGated() {
        assertTrue(LoadoutSlotPolicy.canPick(List.of("cs2guns:ak47_red"), null));
        assertTrue(LoadoutSlotPolicy.canPick(LoadoutSlotPolicy.occupiedOf(List.of("cs2guns:ak47_red")), null));
    }

    @Test
    void aZeusAndADefuseKitDoNotBlockEachOther() {
        assertTrue(LoadoutSlotPolicy.canPick(List.of("x27:zeusx27"), "DEFUSE_KIT"));
        assertTrue(LoadoutSlotPolicy.canPick(List.of("DEFUSE_KIT"), "x27:zeusx27"));
        assertFalse(LoadoutSlotPolicy.canPick(List.of("x27:zeusx27"), "x27:zeusx27"));
    }

    @Test
    void aPileOfGrenadesFillsOnlyTheFreeRoom() {
        assertEquals(1, LoadoutSlotPolicy.grenadeRoom(GrenadeKind.FLASH, 1, 1));
        assertEquals(0, LoadoutSlotPolicy.grenadeRoom(GrenadeKind.FLASH, 1, 4));
        assertEquals(0, LoadoutSlotPolicy.grenadeRoom(GrenadeKind.HE, 1, 1));
        assertEquals(2, LoadoutSlotPolicy.grenadeRoom(GrenadeKind.FLASH, 0, 0));
    }
}
