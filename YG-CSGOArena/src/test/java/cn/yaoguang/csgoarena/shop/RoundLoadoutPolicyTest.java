package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.RoomRules;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundLoadoutPolicyTest {

    @Test
    void survivorsKeepDeadReset() {
        assertTrue(RoundLoadoutPolicy.keepEquipment(true));
        assertFalse(RoundLoadoutPolicy.keepEquipment(false));
        assertFalse(1 > 1 && RoundLoadoutPolicy.keepEquipment(true));
        assertTrue(2 > 1 && RoundLoadoutPolicy.keepEquipment(true));
        assertFalse(RoundLoadoutPolicy.keepEquipment(true, true));
        assertTrue(RoundLoadoutPolicy.keepEquipment(true, false));
    }

    private static boolean needsPistol(int weapons, String... carried) {
        MatchRules rules = MatchRules.of(GameMode.DEFUSAL, RoomRules.CS2.with(RoomRule.WEAPONS, weapons));
        return RoundLoadoutPolicy.needsPistol(rules, LoadoutSlotPolicy.occupiedOf(List.of(carried)));
    }

    @Test
    void aSurvivorWithoutAPistolGetsOne() {
        assertTrue(needsPistol(WeaponGroupPolicy.ALL, "cs2knife:t_knife"));
        assertTrue(needsPistol(WeaponGroupPolicy.ALL, "cs2knife:t_knife", "cs2_wt:ak47", "lrtactical:m67", "DEFUSE_KIT"));
        assertTrue(needsPistol(WeaponGroupPolicy.ALL, "cs2knife:t_knife", "x27:zeus"), "a Zeus is no pistol");
        assertTrue(needsPistol(WeaponGroupPolicy.PISTOLS, "cs2knife:t_knife"));
    }

    @Test
    void whoHasAPistolKeepsItWhicheverItIs() {
        assertFalse(needsPistol(WeaponGroupPolicy.ALL, "cs2knife:t_knife", "cs2guns:glock_17_gold"));
        assertFalse(needsPistol(WeaponGroupPolicy.ALL, "cs2knife:t_knife", "cs2guns:usp_naodong"), "one of the other side");
        assertFalse(needsPistol(WeaponGroupPolicy.ALL, "cs2knife:t_knife", "cs2_wt:deagle", "cs2_wt:ak47"));
    }

    @Test
    void noPistolWhereTheRulesHaveNone() {
        assertFalse(needsPistol(WeaponGroupPolicy.SNIPERS, "cs2knife:t_knife", "cs2_wt:awp"));
        assertFalse(needsPistol(WeaponGroupPolicy.KNIVES, "cs2knife:t_knife"));
    }
}
