package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoadoutReplacePolicyTest {

    @Test
    void buyingAnotherKnifeReplacesTheDefaultBlade() {
        assertEquals(LoadoutReplacePolicy.Outcome.REPLACE,
                LoadoutReplacePolicy.decide(LoadoutSlot.MELEE, List.of("cs2knife:t_knife"),
                        "cs2knife:butterfly_knife", 0, 0));
        assertEquals(LoadoutReplacePolicy.Outcome.ALREADY_OWNED,
                LoadoutReplacePolicy.decide(LoadoutSlot.MELEE, List.of("cs2knife:butterfly_knife"),
                        "cs2knife:butterfly_knife", 0, 0));
        assertEquals(LoadoutReplacePolicy.Outcome.GIVE,
                LoadoutReplacePolicy.decide(LoadoutSlot.MELEE, List.of(), "cs2knife:ct_knife", 0, 0));
    }

    @Test
    void primaryWeaponsShareOneSlot() {
        assertEquals(LoadoutReplacePolicy.Outcome.REPLACE,
                LoadoutReplacePolicy.decide(LoadoutSlot.PRIMARY, List.of("cs2guns:ak47_red"),
                        "cs2guns:awp_beng", 0, 0));
        assertEquals(LoadoutReplacePolicy.Outcome.REPLACE,
                LoadoutReplacePolicy.decide(LoadoutSlot.SECONDARY, List.of("cs2guns:glock_17_gold"),
                        "cs2guns:deagle_fire", 0, 0));
        assertEquals(LoadoutReplacePolicy.Outcome.REPLACE,
                LoadoutReplacePolicy.decide(LoadoutSlot.PRIMARY, List.of("cs2_wt:mac10"),
                        "cs2_wt:mac10", 0, 0));
    }

    @Test
    void grenadeTypesStackIndependently() {
        assertEquals(LoadoutReplacePolicy.Outcome.STACK_OK,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE, List.of(), "lrtactical:m67", 0, 1));
        assertEquals(LoadoutReplacePolicy.Outcome.STACK_OK,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE, List.of("lrtactical:m67"),
                        "lrtactical:flash_grenade", 0, 1));
        assertEquals(LoadoutReplacePolicy.Outcome.STACK_OK,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE, List.of("lrtactical:m67", "lrtactical:flash_grenade"),
                        "lrtactical:smoke_grenade", 0, 1));
        assertEquals(LoadoutReplacePolicy.Outcome.ALREADY_OWNED,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE, List.of("lrtactical:m67"),
                        "lrtactical:m67", 0, 1));
        assertEquals(LoadoutReplacePolicy.Outcome.STACK_LIMIT,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE, List.of(), "lrtactical:m67", 1, 1));
    }

    @Test
    void armorUpgradesInsteadOfReplacingTheChest() {
        assertEquals(LoadoutReplacePolicy.Outcome.ALREADY_OWNED,
                LoadoutReplacePolicy.decideArmor(List.of("KEVLAR"), "KEVLAR"));
        assertEquals(LoadoutReplacePolicy.Outcome.GIVE,
                LoadoutReplacePolicy.decideArmor(List.of("KEVLAR"), "KEVLAR_HELMET"));
        assertEquals(LoadoutReplacePolicy.Outcome.GIVE,
                LoadoutReplacePolicy.decideArmor(List.of("KEVLAR_HELMET"), "KEVLAR"));
        assertEquals(LoadoutReplacePolicy.Outcome.ALREADY_OWNED,
                LoadoutReplacePolicy.decideArmor(List.of("KEVLAR", "KEVLAR_HELMET"), "KEVLAR_HELMET"));
    }
}
