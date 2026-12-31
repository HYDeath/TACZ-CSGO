package cn.yaoguang.csgoarena.domain;

import cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomRulesTest {
    @Test
    void aRoomNobodyTouchedPlaysCs2AndStoresNothing() {
        MatchRules rules = MatchRules.competitive(13);
        assertEquals("", rules.room().encode());
        assertEquals(33, rules.value(RoomRule.FRIENDLY_FIRE_GUNS));
        assertEquals(85, rules.value(RoomRule.FRIENDLY_FIRE_GRENADES));
        assertEquals(100, rules.value(RoomRule.SELF_DAMAGE));
        assertEquals(15 * 20, rules.freezeTicks());
        assertEquals(115 * 20, rules.roundTicks());
        assertEquals(40 * 20, rules.bombTicks());
        assertEquals(List.of(), rules.room().different(GameMode.DEFUSAL));
    }

    @Test
    void aSettingSurvivesStorageAndGoesBackToCs2() {
        RoomRules rules = RoomRules.CS2.with(RoomRule.ROUND_TIME, 90).with(RoomRule.FRIENDLY_FIRE_GUNS, 0);
        assertEquals(rules, RoomRules.decode(rules.encode()));
        assertEquals(List.of(RoomRule.ROUND_TIME, RoomRule.FRIENDLY_FIRE_GUNS), rules.different(GameMode.DEFUSAL));
        assertEquals(RoomRules.CS2, rules.without(RoomRule.ROUND_TIME).without(RoomRule.FRIENDLY_FIRE_GUNS));
    }

    @Test
    void resettingARuleGoesToWhatTheMapSaysAndThenToNoRule() {
        RoomRules map = RoomRules.CS2.with(RoomRule.ROUND_TIME, 90).with(RoomRule.START_MONEY, 800);
        RoomRules once = map.with(RoomRule.ROUND_TIME, 60).reset(RoomRule.ROUND_TIME, map, GameMode.DEFUSAL);
        assertEquals(90, once.own(RoomRule.ROUND_TIME).orElseThrow());
        assertFalse(once.reset(RoomRule.ROUND_TIME, map, GameMode.DEFUSAL).own(RoomRule.ROUND_TIME).isPresent());
        // The map asks for the money of CS2, whatever economy.yml of the server says: that stays, however often it is reset
        RoomRules money = map.with(RoomRule.START_MONEY, 900).reset(RoomRule.START_MONEY, map, GameMode.DEFUSAL);
        assertEquals(800, money.own(RoomRule.START_MONEY).orElseThrow());
        assertEquals(800, money.reset(RoomRule.START_MONEY, map, GameMode.DEFUSAL).own(RoomRule.START_MONEY).orElseThrow());
        assertEquals(RoomRules.CS2, RoomRules.CS2.with(RoomRule.ROUND_TIME, 60).reset(RoomRule.ROUND_TIME, RoomRules.CS2, GameMode.DEFUSAL));
    }

    @Test
    void aValueSetToTheStandardOneIsStillTheRoomsOwn() {
        RoomRules rules = RoomRules.CS2.with(RoomRule.ROUND_TIME, 115);
        assertTrue(rules.own(RoomRule.ROUND_TIME).isPresent());
        assertFalse(RoomRules.CS2.own(RoomRule.ROUND_TIME).isPresent());
        assertEquals(List.of(), rules.different(GameMode.DEFUSAL));
    }

    @Test
    void limitsHoldForPlayersAndForStoredText() {
        for (RoomRule rule : RoomRule.values()) {
            assertThrows(IllegalArgumentException.class, () -> RoomRules.CS2.with(rule, rule.min() - 1), rule.key());
            assertThrows(IllegalArgumentException.class, () -> RoomRules.CS2.with(rule, rule.max() + 1), rule.key());
            for (GameMode mode : GameMode.values()) {
                assertEquals(rule.standard(mode), rule.clamp(rule.standard(mode)), rule.key());
            }
        }
        RoomRules read = RoomRules.decode("round-time=999999;unknown-rule=5;bomb-time=abc;;=3;freeze-time=20");
        assertEquals("freeze-time=20;round-time=1800", read.encode());
        assertEquals(RoomRules.CS2, RoomRules.decode(null));
    }

    @Test
    void everyRuleHasItsOwnKeyAndText() {
        assertEquals(RoomRule.values().length,
                java.util.Arrays.stream(RoomRule.values()).map(RoomRule::key).distinct().count());
        for (RoomRule rule : RoomRule.values()) {
            assertEquals(rule, RoomRule.byKey(rule.key()).orElseThrow());
            assertFalse(rule.text(rule.min()).isBlank());
            assertFalse(rule.text(rule.max()).isBlank());
        }
    }

    @Test
    void anotherMapBringsItsOwnSettingsButKeepsThoseOfTheRoom() {
        RoomRules oldMap = RoomRules.CS2.with(RoomRule.ROUND_TIME, 90);
        RoomRules newMap = RoomRules.CS2.with(RoomRule.BOMB_TIME, 45);
        RoomRules room = RoomRules.CS2.movedTo(RoomRules.CS2, oldMap).with(RoomRule.FREEZE_TIME, 5);
        assertEquals("freeze-time=5;round-time=90", room.encode());
        assertEquals("freeze-time=5;bomb-time=45", room.movedTo(oldMap, newMap).encode());
    }

    @Test
    void theDeathmatchHasItsOwnStandards() {
        MatchRules rules = MatchRules.teamDeathmatch(100);
        assertEquals("", rules.room().encode());
        assertEquals(10 * 20, rules.freezeTicks());
        assertEquals(600 * 20, rules.roundTicks());
        assertFalse(rules.friendlyFire());
        assertEquals(100, rules.regulationTargetWins());
    }

    @Test
    void theServersOwnValueCountsUntilTheRoomSetsOne() {
        try {
            ServerRules.set(RoomRule.START_MONEY, 1000);
            assertEquals(1000, MatchRules.competitive(13).value(RoomRule.START_MONEY));
            assertEquals(List.of(RoomRule.START_MONEY), RoomRules.CS2.different(GameMode.DEFUSAL));
            RoomRules room = RoomRules.CS2.with(RoomRule.START_MONEY, 800);
            assertEquals(800, room.value(RoomRule.START_MONEY, GameMode.DEFUSAL));
            assertEquals(List.of(), room.different(GameMode.DEFUSAL));
        } finally {
            ServerRules.clear();
        }
    }

    @Test
    void whomTheDeadMayWatchIsNoRuleOfTheDeathmatch() {
        assertTrue(RoomRule.of(GameMode.DEFUSAL).contains(RoomRule.SPECTATE));
        assertFalse(RoomRule.of(GameMode.TEAM_DEATHMATCH).contains(RoomRule.SPECTATE));
        assertEquals(List.of(), RoomRules.CS2.with(RoomRule.SPECTATE, 1).different(GameMode.TEAM_DEATHMATCH));
    }

    /** What CS2 plays with, by the names of its own settings. */
    @Test
    void theStandardValuesAreThoseOfCs2() {
        MatchRules cs2 = MatchRules.of(GameMode.DEFUSAL, RoomRules.CS2);
        assertEquals(20, cs2.value(RoomRule.BUY_TIME));
        assertEquals(32, cs2.value(RoomRule.PLANT_TIME));
        assertEquals(100, cs2.value(RoomRule.DEFUSE_TIME));
        assertEquals(50, cs2.value(RoomRule.DEFUSE_KIT_TIME));
        assertEquals(800, cs2.value(RoomRule.START_MONEY));
        assertEquals(10000, cs2.value(RoomRule.OVERTIME_MONEY));
        assertEquals(16000, cs2.value(RoomRule.MAX_MONEY));
        assertTrue(cs2.on(RoomRule.HALF_TIME) && cs2.on(RoomRule.OVERTIME));
        assertFalse(cs2.on(RoomRule.SPECTATE));
    }

    private static Match play(RoomRules rules, int tWins, int ctWins) {
        Match match = new Match("m", java.util.UUID.randomUUID(), MatchRules.of(GameMode.DEFUSAL, rules));
        for (int i = 0; i < tWins + ctWins; i++) {
            Round round = match.startNextRound("r" + i);
            match.beginHalfIfDue();
            Team stable = i < tWins ? Team.T : Team.CT;
            round.startLive();
            round.end(match.sideForStableTeam(stable), RoundEndReason.TIME_EXPIRED);
            match.recordCurrentRound();
        }
        return match;
    }

    @Test
    void withoutOvertimeAnEvenMatchIsADraw() {
        RoomRules short4 = RoomRules.CS2.with(RoomRule.ROUNDS_TO_WIN, 4);
        assertEquals(MatchPhase.OVERTIME, play(short4, 3, 3).phase());
        Match draw = play(short4.with(RoomRule.OVERTIME, 0), 3, 3);
        assertEquals(MatchState.FINISHED, draw.state());
        assertTrue(draw.winner().isEmpty());
    }

    @Test
    void withoutHalfTimeNobodyChangesSides() {
        RoomRules short4 = RoomRules.CS2.with(RoomRule.ROUNDS_TO_WIN, 4);
        assertEquals(Team.CT, play(short4, 3, 1).sideForStableTeam(Team.T));
        assertEquals(Team.T, play(short4.with(RoomRule.HALF_TIME, 0), 3, 1).sideForStableTeam(Team.T));
    }

    @Test
    void theStartMoneyNeverShowsMoreThanTheLimit() {
        RoomRules rules = RoomRules.CS2.with(RoomRule.START_MONEY, 5000).with(RoomRule.MAX_MONEY, 1000);
        assertEquals(1000, rules.value(RoomRule.START_MONEY, GameMode.DEFUSAL));
        assertEquals(1000, rules.value(RoomRule.OVERTIME_MONEY, GameMode.DEFUSAL));
        assertEquals(5000, rules.without(RoomRule.MAX_MONEY).value(RoomRule.START_MONEY, GameMode.DEFUSAL));
    }

    /** The deathmatch protects teammates by itself, so "on" has to be written down there. */
    @Test
    void theFormSwitchesFriendlyFireInBothModes() {
        for (GameMode mode : GameMode.values()) {
            MatchRules rules = MatchRules.of(mode, RoomRules.CS2);
            assertTrue(rules.withFriendlyFire(true).friendlyFire(), mode.name());
            assertEquals(33, rules.withFriendlyFire(true).value(RoomRule.FRIENDLY_FIRE_GUNS));
            assertFalse(rules.withFriendlyFire(false).friendlyFire(), mode.name());
        }
        assertEquals(RoomRules.CS2, MatchRules.competitive(13).withFriendlyFire(true).room());
    }
}
