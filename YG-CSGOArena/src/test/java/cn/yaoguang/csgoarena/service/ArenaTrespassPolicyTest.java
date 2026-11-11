package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static cn.yaoguang.csgoarena.service.ArenaTrespassPolicy.Action;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaTrespassPolicyTest {

    @Test
    void idleWalkInBecomesSpectator() {
        assertEquals(Action.LOCK, ArenaTrespassPolicy.decide(false, false, false, true));
    }

    @Test
    void leaveRestoresPreviousMode() {
        assertEquals(Action.UNLOCK, ArenaTrespassPolicy.decide(false, false, false, false));
    }

    @Test
    void matchPlayersAreNotTouched() {
        assertEquals(Action.FORGET, ArenaTrespassPolicy.decide(false, true, true, true));
    }

    @Test
    void lobbyMembersAreUnlockedSoTheyAreNotStuckSpectating() {
        assertEquals(Action.UNLOCK, ArenaTrespassPolicy.decide(false, true, false, true));
    }

    @Test
    void adminsCanWalkTheMapToPlacePoints() {
        assertEquals(Action.UNLOCK, ArenaTrespassPolicy.decide(true, false, false, true));
    }

    @Test
    void startingCountsAsLiveMatch() {
        assertTrue(ArenaTrespassPolicy.liveMatch("STARTING"));
        assertTrue(ArenaTrespassPolicy.liveMatch("LIVE"));
        assertTrue(ArenaTrespassPolicy.liveMatch("ROUND_END"));
    }
}
