package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuyReplaceDropPolicyTest {

    @Test
    void gunsAndGrenadesDropAtFeetKnivesDoNot() {
        assertTrue(BuyReplaceDropPolicy.dropsAtFeet(LoadoutSlot.PRIMARY));
        assertTrue(BuyReplaceDropPolicy.dropsAtFeet(LoadoutSlot.SECONDARY));
        assertFalse(BuyReplaceDropPolicy.dropsAtFeet(LoadoutSlot.GRENADE));
        assertFalse(BuyReplaceDropPolicy.dropsAtFeet(LoadoutSlot.MELEE));
        assertFalse(BuyReplaceDropPolicy.dropsAtFeet(LoadoutSlot.ARMOR));
    }

    @Test
    void seriesMatchIgnoresC4() {
        assertTrue(BuyReplaceDropPolicy.matchesDisplaced(LoadoutSlot.PRIMARY, "cs2guns:ak47_red"));
        assertTrue(BuyReplaceDropPolicy.matchesDisplaced(LoadoutSlot.PRIMARY, "cs2guns:awp_beng"));
        assertFalse(BuyReplaceDropPolicy.matchesDisplaced(LoadoutSlot.PRIMARY, "cs2guns:glock_17_gold"));
        assertTrue(BuyReplaceDropPolicy.matchesDisplaced(LoadoutSlot.GRENADE, "lrtactical:m67"));
        assertTrue(BuyReplaceDropPolicy.matchesDisplaced(LoadoutSlot.GRENADE, "lrtactical:flash_grenade"));
        assertFalse(BuyReplaceDropPolicy.matchesDisplaced(LoadoutSlot.GRENADE, "lrtactical:c4"));
        assertFalse(BuyReplaceDropPolicy.matchesDisplaced(LoadoutSlot.PRIMARY, "lrtactical:c4"));
    }
}
