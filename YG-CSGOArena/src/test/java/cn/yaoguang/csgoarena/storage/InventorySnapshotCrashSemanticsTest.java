package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.service.ArenaJoinRouter;
import cn.yaoguang.csgoarena.storage.InventorySnapshotStore.State;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Restart keeps an ACTIVE journal when the site AABB was stored, but login
 * still restores the survival pack unless a live reconnect ticket exists.
 * Old journals without bounds escalate to RESTORE_PENDING.
 */
class InventorySnapshotCrashSemanticsTest {

    @Test
    void preparedWithoutBoundsEscalatesToRestorePending() {
        assertEquals(State.RESTORE_PENDING, InventorySnapshotStore.escalateOnStartup(State.PREPARED));
        assertEquals(State.RESTORE_PENDING, InventorySnapshotStore.escalateOnStartup(State.PREPARED, false));
    }

    @Test
    void activeWithoutBoundsEscalatesToRestorePending() {
        assertEquals(State.RESTORE_PENDING, InventorySnapshotStore.escalateOnStartup(State.ACTIVE));
        assertEquals(State.RESTORE_PENDING, InventorySnapshotStore.escalateOnStartup(State.ACTIVE, false));
    }

    @Test
    void journalWithSiteBoundsStaysActiveAcrossRestart() {
        assertEquals(State.ACTIVE, InventorySnapshotStore.escalateOnStartup(State.ACTIVE, true));
        assertEquals(State.ACTIVE, InventorySnapshotStore.escalateOnStartup(State.PREPARED, true));
    }

    @Test
    void terminalAndPendingStatesAreUnchangedOnStartup() {
        assertEquals(State.RESTORE_PENDING, InventorySnapshotStore.escalateOnStartup(State.RESTORE_PENDING, true));
        assertEquals(State.QUARANTINED, InventorySnapshotStore.escalateOnStartup(State.QUARANTINED, true));
        assertEquals(State.RESTORED, InventorySnapshotStore.escalateOnStartup(State.RESTORED, true));
    }

    @Test
    void staleActiveWithoutBoundsRoutesToRestoreAfterRestart() {
        State loaded = InventorySnapshotStore.escalateOnStartup(State.ACTIVE, false);
        ArenaJoinRouter.Action action = ArenaJoinRouter.decide(
                InventorySnapshotStore.needsRestore(loaded),
                false, false, false, false,
                InventorySnapshotStore.hasActiveSnapshot(loaded),
                false);
        assertEquals(ArenaJoinRouter.Action.RESTORE, action);
    }

    @Test
    void staleActiveWithBoundsInsideSiteRestoresWithoutTicket() {
        State loaded = InventorySnapshotStore.escalateOnStartup(State.ACTIVE, true);
        ArenaJoinRouter.Action action = ArenaJoinRouter.decide(
                InventorySnapshotStore.needsRestore(loaded),
                false, false, false, false,
                InventorySnapshotStore.hasActiveSnapshot(loaded),
                true);
        assertEquals(ArenaJoinRouter.Action.RESTORE, action);
    }
}
