package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.service.ReconnectPlanner.Plan;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReconnectPlannerTest {
    private static Plan bomb(boolean sameRound, boolean alive, RoundPhase phase) {
        return ReconnectPlanner.decide(true, true, true, sameRound, alive, phase, false);
    }

    @Test
    void backInTheSameFreezeTimeKeepsTheLife() {
        assertEquals(Plan.REJOIN_ALIVE, bomb(true, true, RoundPhase.FREEZE));
        assertEquals(Plan.SPECTATE_UNTIL_NEXT_ROUND, bomb(true, false, RoundPhase.FREEZE));
    }

    @Test
    void backInALaterFreezeTimePlaysThatRound() {
        assertEquals(Plan.JOIN_FREEZE, bomb(false, true, RoundPhase.FREEZE));
        assertEquals(Plan.JOIN_FREEZE, bomb(false, false, RoundPhase.FREEZE));
    }

    @Test
    void leavingAFightCostsTheLife() {
        for (RoundPhase phase : new RoundPhase[] {RoundPhase.LIVE, RoundPhase.ENDED, null}) {
            assertEquals(Plan.SPECTATE_UNTIL_NEXT_ROUND, bomb(true, true, phase));
            assertEquals(Plan.SPECTATE_UNTIL_NEXT_ROUND, bomb(false, true, phase));
        }
    }

    @Test
    void deathmatchHasNoRoundsToWaitFor() {
        assertEquals(Plan.RESPAWN, ReconnectPlanner.decide(true, true, true, false, false, null, true));
        assertEquals(Plan.REJECT, ReconnectPlanner.decide(true, false, true, false, false, null, true));
    }

    @Test
    void staleTicketsAreRejected() {
        assertEquals(Plan.REJECT, ReconnectPlanner.decide(false, true, true, true, true, RoundPhase.FREEZE, false));
        assertEquals(Plan.REJECT, ReconnectPlanner.decide(true, false, true, true, true, RoundPhase.FREEZE, false));
        assertEquals(Plan.REJECT, ReconnectPlanner.decide(true, true, false, true, true, RoundPhase.FREEZE, false));
    }
}
