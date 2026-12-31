package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.RoomRules;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeaponGroupPolicyTest {
    private static Set<WeaponCategory> sold(int group) {
        return Arrays.stream(WeaponCategory.values())
                .filter(category -> WeaponGroupPolicy.allows(group, category, "cs2_wt:something"))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(WeaponCategory.class)));
    }

    @Test
    void eachGroupSellsItsOwnGuns() {
        assertEquals(EnumSet.allOf(WeaponCategory.class), sold(WeaponGroupPolicy.ALL));
        assertEquals(EnumSet.of(WeaponCategory.PISTOL, WeaponCategory.GRENADE, WeaponCategory.GEAR, WeaponCategory.KNIFE),
                sold(WeaponGroupPolicy.PISTOLS));
        assertEquals(EnumSet.of(WeaponCategory.SNIPER, WeaponCategory.GRENADE, WeaponCategory.GEAR, WeaponCategory.KNIFE),
                sold(WeaponGroupPolicy.SNIPERS));
        assertEquals(EnumSet.of(WeaponCategory.GEAR, WeaponCategory.KNIFE), sold(WeaponGroupPolicy.KNIVES));
    }

    @Test
    void theZeusIsOnlyThereWhenEverythingIs() {
        assertTrue(WeaponGroupPolicy.allows(WeaponGroupPolicy.ALL, WeaponCategory.GEAR, "x27:zeus"));
        for (int group = WeaponGroupPolicy.PISTOLS; group <= WeaponGroupPolicy.KNIVES; group++) {
            assertFalse(WeaponGroupPolicy.allows(group, WeaponCategory.GEAR, "x27:zeus"));
        }
    }

    @Test
    void noFreePistolWhereNoneIsAllowed() {
        MatchRules cs2 = MatchRules.of(GameMode.DEFUSAL, RoomRules.CS2);
        assertTrue(WeaponGroupPolicy.startsWithPistol(cs2));
        assertFalse(WeaponGroupPolicy.startsWithPistol(cs2.withRoom(RoomRules.CS2.with(RoomRule.WEAPONS, WeaponGroupPolicy.KNIVES))));
        assertFalse(WeaponGroupPolicy.startsWithPistol(cs2.withRoom(RoomRules.CS2.with(RoomRule.WEAPONS, WeaponGroupPolicy.SNIPERS))));
    }
}
