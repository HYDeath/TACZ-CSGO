package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArenaJoinRouterTest {

    @Test
    void reconnectableActiveGoesToReconnectNotRestore() {
        assertEquals(ArenaJoinRouter.Action.RECONNECT, ArenaJoinRouter.decide(
                false, true, true, true, true, true, true));
    }

    @Test
    void restorePendingOutsideGoesToRestoreEvenIfRoomLooksReconnectable() {
        assertEquals(ArenaJoinRouter.Action.RESTORE, ArenaJoinRouter.decide(
                true, true, true, true, true, false, false));
    }

    @Test
    void activeInsideSiteWithoutTicketRestores() {
        assertEquals(ArenaJoinRouter.Action.RESTORE, ArenaJoinRouter.decide(
                false, false, false, false, false, true, true));
        assertEquals(ArenaJoinRouter.Action.RESTORE, ArenaJoinRouter.decide(
                true, false, false, false, false, false, true));
    }

    @Test
    void activeOutsideSiteRestoresOriginalBackpack() {
        assertEquals(ArenaJoinRouter.Action.RESTORE, ArenaJoinRouter.decide(
                false, false, false, false, false, true, false));
    }

    @Test
    void noJournalStripsKit() {
        assertEquals(ArenaJoinRouter.Action.STRIP_KIT, ArenaJoinRouter.decide(
                false, false, false, false, false, false, false));
        assertEquals(ArenaJoinRouter.Action.STRIP_KIT, ArenaJoinRouter.decide(
                false, true, false, true, true, false, false));
    }
}
