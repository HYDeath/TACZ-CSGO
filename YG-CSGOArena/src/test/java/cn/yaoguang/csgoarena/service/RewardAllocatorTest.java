package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.ParticipantRewardState;
import cn.yaoguang.csgoarena.domain.ParticipantState;
import cn.yaoguang.csgoarena.domain.RewardDistribution;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RewardAllocatorTest {
    @Test
    void fifteenRoundsProduceThreeThousandAndSeventyThirtyPools() {
        ParticipantRewardState winner = active(Team.T, 15);
        ParticipantRewardState loser = active(Team.CT, 15);
        RewardAllocator.Allocation result = new RewardAllocator().allocate(
                15, Team.T, RewardDistribution.EQUAL, List.of(winner, loser));
        assertEquals(3000, result.totalPool());
        assertEquals(2100, result.winnerPool());
        assertEquals(900, result.loserPool());
        assertEquals(2100, result.payments().get(winner.playerId()));
        assertEquals(900, result.payments().get(loser.playerId()));
    }

    @Test
    void returningAfterThreeAbsentRoundsLosesHalfOnlyOnDefeat() {
        ParticipantRewardState winner = active(Team.T, 5);
        ParticipantRewardState loser = active(Team.CT, 2);
        loser.disconnect();
        loser.commitRound(false);
        loser.commitRound(false);
        loser.commitRound(false);
        loser.reconnect();
        loser.activateForNextRound();
        loser.commitRound(true);

        RewardAllocator.Allocation result = new RewardAllocator().allocate(
                5, Team.T, RewardDistribution.EQUAL, List.of(winner, loser));
        assertEquals(150, result.payments().get(loser.playerId()));
        assertEquals(150, result.returnedToTreasury());
    }

    @Test
    void absentAtSettlementReceivesNothing() {
        ParticipantRewardState winner = active(Team.T, 5);
        ParticipantRewardState absent = active(Team.CT, 2);
        absent.disconnect();
        absent.commitRound(false);
        RewardAllocator.Allocation result = new RewardAllocator().allocate(
                5, Team.T, RewardDistribution.EQUAL, List.of(winner, absent));
        assertEquals(null, result.payments().get(absent.playerId()));
        assertEquals(300, result.returnedToTreasury());
    }

    @Test
    void tdmPaysOnlyEligiblePlayers() {
        ParticipantRewardState present = active(Team.T, 1);
        ParticipantRewardState quit = active(Team.T, 1);
        quit.leave();
        ParticipantRewardState loser = active(Team.CT, 1);
        var teams = java.util.Map.of(present.playerId(), Team.T, quit.playerId(), Team.T, loser.playerId(), Team.CT);
        RewardAllocator.Allocation result = new RewardAllocator().allocateTdm(
                2000, Team.T, java.util.Map.of(), teams, List.of(present, quit, loser));
        assertEquals(1400, result.payments().get(present.playerId()));
        assertEquals(null, result.payments().get(quit.playerId()));
        assertEquals(600, result.payments().get(loser.playerId()));
    }

    private static ParticipantRewardState active(Team team, int rounds) {
        ParticipantRewardState state = new ParticipantRewardState(
                UUID.randomUUID(), team, ParticipantState.ACTIVE);
        for (int i = 0; i < rounds; i++) state.commitRound(true);
        return state;
    }

    @Test
    void aShortMatchIsWorthLess() {
        assertEquals(2000L, RewardAllocator.tdmPool(100));
        assertEquals(1000L, RewardAllocator.tdmPool(50));
        assertEquals(2000L, RewardAllocator.tdmPool(200));
    }
}
