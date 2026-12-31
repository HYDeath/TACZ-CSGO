package cn.yaoguang.csgoarena.gui;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.RoomRules;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomRulesGuiTest {
    @Test
    void clicksStopAtTheLimitsAndChoicesGoRound() {
        assertEquals(120, RoomRulesGui.next(RoomRule.ROUND_TIME, 115, true, false));
        assertEquals(65, RoomRulesGui.next(RoomRule.ROUND_TIME, 115, false, true));
        assertEquals(20, RoomRulesGui.next(RoomRule.ROUND_TIME, 22, false, false));
        assertEquals(1800, RoomRulesGui.next(RoomRule.ROUND_TIME, 1790, true, true));
        assertEquals(1, RoomRulesGui.next(RoomRule.WEAPONS, 0, true, false));
        assertEquals(0, RoomRulesGui.next(RoomRule.WEAPONS, 3, true, false));
        assertEquals(3, RoomRulesGui.next(RoomRule.WEAPONS, 0, false, false));
        assertEquals(0, RoomRulesGui.next(RoomRule.OVERTIME, 1, true, true));
    }

    @Test
    void everyClickLeadsToAValueTheRoomTakes() {
        for (RoomRule rule : RoomRule.values()) {
            for (boolean up : new boolean[]{true, false}) {
                for (boolean fast : new boolean[]{true, false}) {
                    for (int start : new int[]{rule.min(), rule.max(), rule.standard(GameMode.DEFUSAL)}) {
                        RoomRules.CS2.with(rule, RoomRulesGui.next(rule, start, up, fast));
                    }
                }
            }
        }
    }

    @Test
    void allRulesOfAModeFitIntoTheChest() {
        for (GameMode mode : GameMode.values()) assertTrue(RoomRule.of(mode).size() <= 45, mode.name());
    }

    @Test
    void aClientHearsOfItsRoomWhenItWaitsThereAndWhenItIsGone() {
        java.util.UUID one = java.util.UUID.randomUUID();
        java.util.UUID other = java.util.UUID.randomUUID();
        assertTrue(RoomRulesGui.isNews(null, one, true));
        assertTrue(RoomRulesGui.isNews(one, null, false));
        assertTrue(RoomRulesGui.isNews(one, other, false));
        assertEquals(false, RoomRulesGui.isNews(null, null, false));
        assertEquals(false, RoomRulesGui.isNews(one, one, true));
        // The match is over and the room about to close: their keys belong to the others again.
        assertEquals(false, RoomRulesGui.isNews(null, one, false));
    }

    @Test
    void playersReadWhatIsDifferent() {
        assertEquals("", RoomRulesGui.differences(RoomRules.CS2, GameMode.DEFUSAL));
        assertEquals("回合时间 90 秒§7、§f可用武器 只用刀", RoomRulesGui.differences(
                RoomRules.CS2.with(RoomRule.WEAPONS, 3).with(RoomRule.ROUND_TIME, 90), GameMode.DEFUSAL));
        RoomDefinition before = new RoomDefinition("room", "map", 2, 10, 13);
        RoomDefinition after = before.withMidJoin(false).withRules(before.rules().withRoom(
                RoomRules.CS2.with(RoomRule.ROUND_TIME, 90)));
        assertEquals("回合时间 115 秒 → 90 秒§7、§f中途加入 关", RoomRulesGui.changes(before, after));
    }
}
