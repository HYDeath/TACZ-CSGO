package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SideSwapPolicyTest {
    @Test
    void sidesChangeAfterTheFirstHalf() {
        assertEquals(12, SideSwapPolicy.regulationHalfLength(13));
        assertEquals(HalfStart.NONE, SideSwapPolicy.halfStart(MatchPhase.REGULATION, 11, 13, 0, true));
        assertEquals(HalfStart.SWAP_SIDES, SideSwapPolicy.halfStart(MatchPhase.REGULATION, 12, 13, 0, true));
        assertEquals(HalfStart.NONE, SideSwapPolicy.halfStart(MatchPhase.REGULATION, 13, 13, 0, true));
        assertEquals(HalfStart.SWAP_SIDES, SideSwapPolicy.halfStart(MatchPhase.REGULATION, 7, 8, 0, true));
    }

    @Test
    void everyOvertimeStartsOnTheSameSidesAndSwapsAfterThreeRounds() {
        assertEquals(HalfStart.KEEP_SIDES, SideSwapPolicy.halfStart(MatchPhase.OVERTIME, 24, 13, 0, true));
        assertEquals(HalfStart.NONE, SideSwapPolicy.halfStart(MatchPhase.OVERTIME, 25, 13, 1, true));
        assertEquals(HalfStart.NONE, SideSwapPolicy.halfStart(MatchPhase.OVERTIME, 26, 13, 2, true));
        assertEquals(HalfStart.SWAP_SIDES, SideSwapPolicy.halfStart(MatchPhase.OVERTIME, 27, 13, 3, true));
        assertEquals(HalfStart.KEEP_SIDES, SideSwapPolicy.halfStart(MatchPhase.OVERTIME, 30, 13, 0, true));
        assertEquals(HalfStart.NONE, SideSwapPolicy.halfStart(MatchPhase.FINISHED, 30, 13, 0, true));
    }

    @Test
    void aVoidedRoundDoesNotMoveTheChangeOfSides() {
        Match match = new Match("m", UUID.randomUUID(), MatchRules.competitive(5));
        play(match, "r1", Team.T);
        match.startNextRound("voided").abort();
        play(match, "r2", Team.T);
        play(match, "r3", Team.CT);
        match.startNextRound("r4");
        assertEquals(HalfStart.NONE, match.beginHalfIfDue(), "three rounds played, the half has four");
        finish(match, Team.CT);

        match.startNextRound("r5");
        assertEquals(HalfStart.SWAP_SIDES, match.beginHalfIfDue());
        assertEquals(Team.CT, match.stableTeamOnSide(Team.T));
        match.currentRound().orElseThrow().abort();
        match.startNextRound("r5-again");
        assertEquals(HalfStart.NONE, match.beginHalfIfDue(), "the replayed round keeps the new sides");
        assertEquals(Team.CT, match.stableTeamOnSide(Team.T));
    }

    private static void play(Match match, String id, Team winner) {
        match.startNextRound(id);
        assertEquals(HalfStart.NONE, match.beginHalfIfDue());
        finish(match, winner);
    }

    private static void finish(Match match, Team winner) {
        Round round = match.currentRound().orElseThrow();
        round.startLive();
        round.end(winner, RoundEndReason.TEAM_ELIMINATED);
        assertTrue(match.recordCurrentRound());
    }
}
