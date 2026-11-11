package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchWinnerPolicyTest {

    @Test
    void higherScoreWinsAndTieIsEmpty() {
        assertEquals(Team.T, MatchWinnerPolicy.regulationWinner(13, 11).orElseThrow());
        assertEquals(Team.CT, MatchWinnerPolicy.regulationWinner(11, 13).orElseThrow());
        assertTrue(MatchWinnerPolicy.regulationWinner(12, 12).isEmpty());
        assertTrue(MatchWinnerPolicy.regulationWinner(0, 0).isEmpty());
    }
}
