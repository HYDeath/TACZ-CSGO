package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.CsgoRoomState.Rule;
import com.tacz.guns.csgo.client.CsgoRoomState.Unit;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoRoomStateTest {
    private static Rule rule(Unit unit, String lowest, int min, int max, int step, int value, String... choices) {
        return new Rule("key", "label", "group", "hint", unit, List.of(choices), lowest, min, max, step, 0, value, false);
    }

    @Test
    void textsReadAsOnTheServer() {
        assertEquals("$800", rule(Unit.MONEY, "$0", 0, 60_000, 100, 800).text(800));
        assertEquals("3.2 秒", rule(Unit.TENTHS, "0.5 秒", 5, 200, 1, 32).text(32));
        assertEquals("10 秒", rule(Unit.TENTHS, "0.5 秒", 5, 300, 5, 100).text(100));
        assertEquals("关", rule(Unit.PERCENT, "关", 0, 100, 1, 0).text(0));
        assertEquals("33%", rule(Unit.PERCENT, "关", 0, 100, 1, 0).text(33));
        assertEquals("跟着胜利音乐", rule(Unit.SECONDS, "跟着胜利音乐", 0, 30, 1, 0).text(0));
        assertEquals("b", rule(Unit.CHOICE, "", 0, 1, 1, 0, "a", "b").text(1));
    }

    @Test
    void stepsStopAtTheLimitsAndChoicesGoRound() {
        assertEquals(60_000, rule(Unit.MONEY, "", 0, 60_000, 100, 59_950).next(true, false));
        assertEquals(1_800, rule(Unit.MONEY, "", 0, 60_000, 100, 800).next(true, true));
        assertEquals(0, rule(Unit.MONEY, "", 0, 60_000, 100, 800).next(false, true));
        assertEquals(0, rule(Unit.CHOICE, "", 0, 2, 1, 2, "a", "b", "c").next(true, false));
        assertEquals(2, rule(Unit.CHOICE, "", 0, 2, 1, 0, "a", "b", "c").next(false, true));
        assertTrue(rule(Unit.SWITCH, "", 0, 1, 1, 0).choice());
        assertEquals(1, rule(Unit.SWITCH, "", 0, 1, 1, 0).next(false, false));
    }
}
