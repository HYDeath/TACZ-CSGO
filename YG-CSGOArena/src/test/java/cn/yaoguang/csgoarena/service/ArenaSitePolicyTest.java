package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.storage.InventorySnapshotStore.State;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaSitePolicyTest {

    @Test
    void restartInsideKeepsActiveJournal() {
        assertEquals(State.ACTIVE, ArenaSitePolicy.escalateOnStartup(State.ACTIVE, true));
        assertEquals(State.ACTIVE, ArenaSitePolicy.escalateOnStartup(State.PREPARED, true));
        assertEquals(ArenaSitePolicy.JoinAction.RESTORE, ArenaSitePolicy.onJoin(
                false, true, false, false, false, false, true));
    }

    @Test
    void journalWithoutReconnectTicketAlwaysRestores() {
        assertEquals(ArenaSitePolicy.JoinAction.RESTORE, ArenaSitePolicy.onJoin(
                true, false, false, false, false, false, true));
        assertEquals(ArenaSitePolicy.JoinAction.RESTORE, ArenaSitePolicy.onJoin(
                false, true, true, true, false, true, true));
    }

    @Test
    void leaveSiteOrLoginOutsideRestores() {
        assertEquals(ArenaSitePolicy.JoinAction.RESTORE, ArenaSitePolicy.onJoin(
                false, true, false, false, false, false, false));
        assertEquals(ArenaSitePolicy.JoinAction.RESTORE, ArenaSitePolicy.onJoin(
                true, false, false, false, false, false, false));
        assertFalse(ArenaSitePolicy.keepJournalOnQuit(false));
        assertTrue(ArenaSitePolicy.keepJournalOnQuit(true));
    }

    @Test
    void reconnectStillWinsWhenInsideLiveRoom() {
        assertEquals(ArenaSitePolicy.JoinAction.RECONNECT, ArenaSitePolicy.onJoin(
                false, true, true, true, true, true, true));
    }

    @Test
    void oldJournalWithoutBoundsStillEscalates() {
        assertEquals(State.RESTORE_PENDING, ArenaSitePolicy.escalateOnStartup(State.ACTIVE, false));
        assertEquals(State.RESTORE_PENDING, ArenaSitePolicy.escalateOnStartup(State.PREPARED, false));
    }

    @Test
    void liveMatchParticipantNeverRestoresOnSiteLeave() {
        assertFalse(ArenaSitePolicy.restoreOnSiteLeave(true, true));
        assertTrue(ArenaSitePolicy.restoreOnSiteLeave(true, false));
        assertFalse(ArenaSitePolicy.restoreOnSiteLeave(false, false));
        assertFalse(ArenaSitePolicy.restoreOnSiteLeave(false, true));
    }

    @Test
    void noJournalStripsKit() {
        assertEquals(ArenaSitePolicy.JoinAction.STRIP_KIT, ArenaSitePolicy.onJoin(
                false, false, false, false, false, false, false));
    }
}
