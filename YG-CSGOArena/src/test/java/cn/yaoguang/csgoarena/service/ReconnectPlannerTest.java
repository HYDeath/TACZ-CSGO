package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.service.ReconnectPlanner.Plan;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReconnectPlannerTest {

    @Test
    void aliveSameRoundRejoinsAlive() {
        assertEquals(Plan.REJOIN_ALIVE, ReconnectPlanner.decide(true, true, true, true, true));
    }

    @Test
    void deadPlayerOnlySpectatesEvenInSameRound() {
        // 死亡后重连只能观战，不能重新获得本回合生命
        assertEquals(Plan.SPECTATE_UNTIL_NEXT_ROUND,
                ReconnectPlanner.decide(true, true, true, true, false));
    }

    @Test
    void roundMovedOnGoesToNextRoundSpawnFlow() {
        // 回合结束后重连进入下一回合出生流程（先观战，回合开始自动参战）
        assertEquals(Plan.SPECTATE_UNTIL_NEXT_ROUND,
                ReconnectPlanner.decide(true, true, true, false, true));
        assertEquals(Plan.SPECTATE_UNTIL_NEXT_ROUND,
                ReconnectPlanner.decide(true, true, true, false, false));
    }

    @Test
    void staleTicketsAreRejected() {
        assertEquals(Plan.REJECT, ReconnectPlanner.decide(false, true, true, true, true));
        assertEquals(Plan.REJECT, ReconnectPlanner.decide(true, false, true, true, true));
        assertEquals(Plan.REJECT, ReconnectPlanner.decide(true, true, false, true, true));
    }
}
