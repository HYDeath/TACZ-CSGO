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
                        "cs2_wt:mp9", 0, 0));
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
    void twoFlashbangsOneOfEverythingElseFourInTotal() {
        String flash = "lrtactical:flash_grenade";
        assertEquals(LoadoutReplacePolicy.Outcome.STACK_OK,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE, List.of(flash), flash, 1, 2));
        assertEquals(LoadoutReplacePolicy.Outcome.ALREADY_OWNED,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE, List.of(flash, flash), flash, 0, 2));
        assertEquals(LoadoutReplacePolicy.Outcome.STACK_LIMIT,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE, List.of(), flash, 2, 2));
        assertEquals(LoadoutReplacePolicy.Outcome.ALREADY_OWNED,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE,
                        List.of("lrtactical:smoke_grenade"), "lrtactical:smoke_grenade", 0, 1));
        // 2 flash + HE: smoke is the fourth and last grenade
        assertEquals(LoadoutReplacePolicy.Outcome.STACK_OK,
                LoadoutReplacePolicy.decide(LoadoutSlot.GRENADE,
                        List.of(flash, flash, "lrtactical:m67"), "lrtactical:smoke_grenade", 0, 1));
    }

    @Test
    void pickingUpGrenadesFollowsTheSameCounts() {
        assertEquals(true, LoadoutSlotPolicy.canPickGrenade(GrenadeKind.FLASH, 1, 1, 1));
        assertEquals(false, LoadoutSlotPolicy.canPickGrenade(GrenadeKind.FLASH, 2, 2, 1));
        assertEquals(false, LoadoutSlotPolicy.canPickGrenade(GrenadeKind.FLASH, 1, 1, 2));
        assertEquals(false, LoadoutSlotPolicy.canPickGrenade(GrenadeKind.HE, 1, 1, 1));
        assertEquals(true, LoadoutSlotPolicy.canPickGrenade(GrenadeKind.SMOKE, 0, 3, 1));
        assertEquals(false, LoadoutSlotPolicy.canPickGrenade(GrenadeKind.SMOKE, 0, 4, 1));
    }

    @Test
    void helmetAloneCostsTheDifferenceWhenTheVestIsWorn() {
        assertEquals(1000, LoadoutReplacePolicy.armorPrice("KEVLAR_HELMET", 1000, 650, false, false));
        assertEquals(350, LoadoutReplacePolicy.armorPrice("KEVLAR_HELMET", 1000, 650, true, false));
        assertEquals(650, LoadoutReplacePolicy.armorPrice("KEVLAR", 650, 650, false, false));
        // helmet kept, vest worn down: pay for the vest only
        assertEquals(650, LoadoutReplacePolicy.armorPrice("KEVLAR_HELMET", 1000, 650, false, true));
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

    @Test
    void theGunInHandIsNotSoldASecondTime() {
        assertEquals(LoadoutReplacePolicy.Outcome.ALREADY_OWNED, LoadoutReplacePolicy.decide(
                LoadoutSlot.PRIMARY, java.util.List.of("cs2_wt:ak47"), "cs2_wt:ak47", 0, 0));
        assertEquals(LoadoutReplacePolicy.Outcome.STACK_LIMIT, LoadoutReplacePolicy.decide(
                LoadoutSlot.UTILITY, java.util.List.of(), "x27:zeusx27", 5, 5));
    }
}
