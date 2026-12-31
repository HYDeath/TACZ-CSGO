package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeathDropPolicyTest {

    @Test
    void deathDropsPrimaryAndDefuseKit() {
        assertTrue(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.PRIMARY));
        assertFalse(DeathDropPolicy.shouldDrop("throwable", LoadoutSlot.GRENADE)); // chosen on their own
        assertTrue(DeathDropPolicy.shouldDrop("defuse", LoadoutSlot.UTILITY));
        assertFalse(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.SECONDARY));
        assertFalse(DeathDropPolicy.shouldDrop("melee", LoadoutSlot.MELEE));
        assertFalse(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.MELEE));
        assertFalse(DeathDropPolicy.shouldDrop(null, LoadoutSlot.PRIMARY));
    }

    @Test
    void pistolDropsOnlyWhenThereIsNoPrimary() {
        assertTrue(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.SECONDARY, false));
        assertFalse(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.SECONDARY, true));
        assertTrue(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.PRIMARY, true));
        // mp_death_drop_taser 1
        assertTrue(DeathDropPolicy.shouldDrop("gun", LoadoutSlot.UTILITY, true));
        assertFalse(DeathDropPolicy.shouldDrop("melee", LoadoutSlot.MELEE, false));
    }

    /** All of them; or the one in the hand, else the most valuable; or none. */
    @Test
    void theRoomSaysHowManyGrenadesAreDropped() {
        var he = new DeathDropPolicy.Grenade(HotbarSlots.HE, 300, false);
        var flash = new DeathDropPolicy.Grenade(HotbarSlots.FLASH, 200, false);
        var smoke = new DeathDropPolicy.Grenade(HotbarSlots.SMOKE, 300, false);
        assertEquals(smoke, DeathDropPolicy.grenade(List.of(flash, smoke)));
        assertEquals(he, DeathDropPolicy.grenade(List.of(he, flash, smoke)));
        var held = new DeathDropPolicy.Grenade(HotbarSlots.FLASH, 200, true);
        assertEquals(held, DeathDropPolicy.grenade(List.of(he, held, smoke)));
        assertNull(DeathDropPolicy.grenade(List.of()));
        assertEquals(List.of(he, flash, smoke), DeathDropPolicy.grenades(0, List.of(he, flash, smoke)));
        assertEquals(List.of(held), DeathDropPolicy.grenades(1, List.of(he, held, smoke)));
        assertEquals(List.of(), DeathDropPolicy.grenades(1, List.of()));
        assertEquals(List.of(), DeathDropPolicy.grenades(2, List.of(he, held, smoke)));
        assertEquals("全部", cn.yaoguang.csgoarena.domain.RoomRule.DEATH_GRENADES.choices().getFirst());
    }
}
