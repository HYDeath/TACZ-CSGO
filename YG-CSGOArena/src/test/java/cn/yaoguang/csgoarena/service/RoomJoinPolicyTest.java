package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomJoinPolicyTest {

    @Test
    void autoPlayBalancesTowardFewerSide() {
        assertEquals(Team.T, RoomJoinPolicy.autoPlayTeam(0, 0));
        assertEquals(Team.T, RoomJoinPolicy.autoPlayTeam(1, 1));
        assertEquals(Team.CT, RoomJoinPolicy.autoPlayTeam(2, 1));
        assertEquals(Team.T, RoomJoinPolicy.autoPlayTeam(1, 3));
    }

    @Test
    void liveRoomsAreJoinableWhenMidJoinAllowed() {
        assertTrue(RoomJoinPolicy.playJoinable(false, true, true, false));
        assertFalse(RoomJoinPolicy.playJoinable(false, true, false, false));
        assertFalse(RoomJoinPolicy.playJoinable(false, true, true, true));
        assertTrue(RoomJoinPolicy.playJoinable(true, false, false, false));
        assertFalse(RoomJoinPolicy.playJoinable(false, true, true, false, true));
        assertTrue(RoomJoinPolicy.playJoinable(true, false, true, false, true));
    }

    @Test
    void spectatorsKeepLobbyWhileCombatantsCloseIt() {
        assertFalse(RoomJoinPolicy.closeLobbyGui(true, true));
        assertTrue(RoomJoinPolicy.closeLobbyGui(true, false));
        assertFalse(RoomJoinPolicy.closeLobbyGui(false, false));
    }
}
