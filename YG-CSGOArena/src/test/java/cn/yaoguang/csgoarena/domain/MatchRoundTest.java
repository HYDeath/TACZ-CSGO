package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MatchRoundTest {
    @Test
    void nextRoundOnlyAfterCurrentRoundEnded() {
        Match match = new Match("match-ready", UUID.randomUUID(), MatchRules.competitive(5));
        assertTrue(match.canStartNextRound());
        match.startNextRound("r1");
        assertFalse(match.canStartNextRound());
        match.currentRound().orElseThrow().startLive();
        match.currentRound().orElseThrow().end(Team.T, RoundEndReason.TEAM_ELIMINATED);
        match.recordCurrentRound();
        assertTrue(match.canStartNextRound());
        assertEquals(MatchState.RUNNING, match.state());
    }

    @Test
    void theWarmupIsNoRound() {
        Match match = new Match("match-1", UUID.randomUUID(), MatchRules.competitive(13));
        Round warmup = match.startWarmup("warmup-1");
        assertTrue(match.warmup());
        assertEquals(RoundPhase.LIVE, warmup.phase());
        assertFalse(match.canStartNextRound());
        assertThrows(IllegalStateException.class, () -> match.startWarmup("warmup-2"));
        warmup.end(Team.T, RoundEndReason.TEAM_ELIMINATED);
        assertThrows(IllegalStateException.class, match::recordCurrentRound);
        match.endWarmup();
        assertFalse(match.warmup());
        assertTrue(match.currentRound().isEmpty());
        assertEquals(0, match.tScore() + match.ctScore() + match.completedRounds());
        assertEquals(1, match.startNextRound("round-1").number());
        assertThrows(IllegalStateException.class, () -> match.startWarmup("warmup-3"), "only before the first round");
    }

    @Test
    void whatThePauseBetweenTheHalvesLeadsTo() {
        Match match = new Match("match-1", UUID.randomUUID(), MatchRules.competitive(3));
        complete(match, "r1", Team.T);
        assertEquals(HalfStart.NONE, match.nextHalfStart());
        complete(match, "r2", Team.CT);
        assertEquals(HalfStart.SWAP_SIDES, match.nextHalfStart());
        complete(match, "r3", Team.T);
        assertEquals(HalfStart.NONE, match.nextHalfStart());
        complete(match, "r4", Team.CT);
        assertEquals(MatchPhase.OVERTIME, match.phase());
        assertEquals(HalfStart.KEEP_SIDES, match.nextHalfStart());
    }

    @Test
    void roundRequiresFreezeLiveEndedOrder() {
        Round round = new Round("round-1", 1);
        assertThrows(IllegalStateException.class,
                () -> round.end(Team.T, RoundEndReason.TEAM_ELIMINATED));
        round.startLive();
        round.end(Team.CT, RoundEndReason.BOMB_DEFUSED);
        assertEquals(RoundPhase.ENDED, round.phase());
        assertEquals(Team.CT, round.winner().orElseThrow());
        assertThrows(IllegalStateException.class, round::startLive);
        assertThrows(IllegalStateException.class,
                () -> round.end(Team.T, RoundEndReason.ADMIN));
    }

    @Test
    void matchEntersMr3AtRegulationTieAndWinsOvertimeBlock() {
        Match match = new Match("match-1", UUID.randomUUID(), MatchRules.competitive(5));
        for (int i = 1; i <= 8; i++) {
            complete(match, "round-" + i, i % 2 == 0 ? Team.CT : Team.T);
        }
        assertEquals(4, match.tScore());
        assertEquals(4, match.ctScore());
        assertEquals(MatchPhase.OVERTIME, match.phase());
        assertEquals(1, match.overtimeIndex());
        assertEquals(8, match.effectiveWinTarget());

        complete(match, "ot-1", Team.T);
        complete(match, "ot-2", Team.T);
        complete(match, "ot-3", Team.CT);
        assertTrue(match.sidesSwappedInOvertime());
        complete(match, "ot-4", Team.T);
        assertTrue(match.winner().isEmpty());
        complete(match, "ot-5", Team.T);
        assertEquals(MatchState.FINISHED, match.state());
        assertEquals(Team.T, match.winner().orElseThrow());
        assertEquals(8, match.tScore());
        assertEquals(5, match.ctScore());
    }

    @Test
    void tiedMr3BlockStartsAnotherWithoutRoundLimit() {
        Match match = new Match("match-2", UUID.randomUUID(), MatchRules.competitive(5));
        for (int i = 1; i <= 8; i++) complete(match, "reg-" + i, i % 2 == 0 ? Team.CT : Team.T);
        for (int i = 1; i <= 6; i++) complete(match, "ot-" + i, i % 2 == 0 ? Team.CT : Team.T);
        assertEquals(MatchPhase.OVERTIME, match.phase());
        assertEquals(2, match.overtimeIndex());
        assertEquals(0, match.overtimeRoundInBlock());
        assertEquals(7, match.tScore());
        assertEquals(7, match.ctScore());
        assertEquals(11, match.effectiveWinTarget());
        assertEquals(MatchState.RUNNING, match.state());
    }

    @Test
    void hudSideScoreFollowsPlayersOntoTheNewColour() {
        Match match = new Match("match-hud-sides", UUID.randomUUID(), MatchRules.competitive(5));
        for (int i = 1; i <= 4; i++) complete(match, "first-" + i, Team.T);
        assertEquals(4, match.sideScore(Team.T));
        assertEquals(0, match.sideScore(Team.CT));
        match.swapSides();
        assertEquals(0, match.sideScore(Team.T));
        assertEquals(4, match.sideScore(Team.CT));
        assertEquals(4, match.tScore());
        assertEquals(0, match.ctScore());
        complete(match, "second-1", Team.CT);
        assertEquals(5, match.sideScore(Team.CT));
        assertEquals(0, match.sideScore(Team.T));
    }

    @Test
    void stableTeamScoresSurviveRegulationSideSwap() {
        Match match = new Match("match-sides", UUID.randomUUID(), MatchRules.competitive(5));
        for (int i = 1; i <= 4; i++) complete(match, "first-" + i, Team.T);
        match.swapSides();
        complete(match, "second-1", Team.CT);
        assertEquals(5, match.tScore());
        assertEquals(0, match.ctScore());
        assertEquals(MatchState.FINISHED, match.state());
    }

    @Test
    void overtimeSideSwapKeepsStableTeamScore() {
        Match match = new Match("match-ot-sides", UUID.randomUUID(), MatchRules.competitive(5));
        for (int i = 1; i <= 8; i++) complete(match, "reg-" + i, i % 2 == 0 ? Team.CT : Team.T);
        complete(match, "ot-1", Team.T);
        complete(match, "ot-2", Team.T);
        complete(match, "ot-3", Team.CT);
        match.swapSides();
        complete(match, "ot-4", Team.CT);
        complete(match, "ot-5", Team.CT);
        assertEquals(4, match.overtimeTScore());
        assertEquals(1, match.overtimeCtScore());
        assertEquals(MatchState.FINISHED, match.state());
        assertEquals(Team.T, match.winner().orElseThrow(), "the original team, not the side it played last");
    }

    @Test
    void duplicateRoundSubmissionIsIdempotent() {
        Match match = new Match("match-3", UUID.randomUUID(), MatchRules.competitive(5));
        Round round = match.startNextRound("round-1");
        round.startLive();
        round.end(Team.T, RoundEndReason.TEAM_ELIMINATED);
        assertTrue(match.recordCurrentRound());
        assertFalse(match.recordCurrentRound());
        assertEquals(1, match.tScore());
    }

    @Test
    void targetWinsMustBeBetweenFiveAndSixteen() {
        assertThrows(IllegalArgumentException.class, () -> MatchRules.competitive(1));
        assertDoesNotThrow(() -> MatchRules.competitive(2));
        assertDoesNotThrow(() -> MatchRules.competitive(15));
        assertDoesNotThrow(() -> MatchRules.competitive(30));
        assertThrows(IllegalArgumentException.class, () -> MatchRules.competitive(31));
    }

    @Test
    void theRoundThatEndsTheMatchIsKnownBefore() {
        var random = new java.util.Random(7);
        for (int run = 0; run < 2_000; run++) {
            Match match = new Match("match-" + run, UUID.randomUUID(), MatchRules.competitive(2 + run % 12));
            assertFalse(match.endsIfWonBy(Team.T));
            for (int round = 1; match.state() != MatchState.FINISHED; round++) {
                match.startNextRound("r" + round);
                match.beginHalfIfDue();
                Team winner = random.nextBoolean() ? Team.T : Team.CT;
                boolean last = match.endsIfWonBy(winner);
                boolean swap = match.lastRoundBeforeSwap();
                match.currentRound().orElseThrow().startLive();
                match.currentRound().orElseThrow().end(winner, RoundEndReason.TEAM_ELIMINATED);
                match.recordCurrentRound();
                assertEquals(match.state() == MatchState.FINISHED, last, "round " + round + " of match " + run);
                if (!last) assertEquals(match.nextHalfStart() == HalfStart.SWAP_SIDES, swap, "round " + round + " of match " + run);
            }
            assertFalse(match.endsIfWonBy(Team.T));
        }
    }

    private static void complete(Match match, String roundId, Team winner) {
        Round round = match.startNextRound(roundId);
        round.startLive();
        round.end(winner, RoundEndReason.TEAM_ELIMINATED);
        assertTrue(match.recordCurrentRound());
    }

    @Test
    void legacyRoomConstructorCreatesCompetitiveRules() {
        RoomDefinition room = new RoomDefinition("room", "de_test", 2, 10, 8);
        assertEquals(8, room.roundsToWin());
        assertEquals(8, room.rules().roundsToWin());
        assertTrue(room.rules().permits(RoundPhase.LIVE,
                cn.yaoguang.csgoarena.service.CombatActionService.ActionType.GUN_FIRE));
    }
}
