package cn.yaoguang.csgoarena.storage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InventorySnapshotSemanticsTest {

    @Test
    void activeIsNotNeedsRestore() {
        assertFalse(InventorySnapshotStore.needsRestore(InventorySnapshotStore.State.ACTIVE));
        assertFalse(InventorySnapshotStore.needsRestore(InventorySnapshotStore.State.PREPARED));
        assertFalse(InventorySnapshotStore.needsRestore(InventorySnapshotStore.State.RESTORED));
        assertFalse(InventorySnapshotStore.needsRestore((InventorySnapshotStore.State) null));
    }

    @Test
    void restorePendingAndQuarantinedNeedRestore() {
        assertTrue(InventorySnapshotStore.needsRestore(InventorySnapshotStore.State.RESTORE_PENDING));
        assertTrue(InventorySnapshotStore.needsRestore(InventorySnapshotStore.State.QUARANTINED));
    }

    @Test
    void preparedAndActiveCountAsActiveSnapshots() {
        assertTrue(InventorySnapshotStore.hasActiveSnapshot(InventorySnapshotStore.State.PREPARED));
        assertTrue(InventorySnapshotStore.hasActiveSnapshot(InventorySnapshotStore.State.ACTIVE));
        assertFalse(InventorySnapshotStore.hasActiveSnapshot(InventorySnapshotStore.State.RESTORE_PENDING));
        assertFalse(InventorySnapshotStore.hasActiveSnapshot(InventorySnapshotStore.State.QUARANTINED));
        assertFalse(InventorySnapshotStore.hasActiveSnapshot(InventorySnapshotStore.State.RESTORED));
    }

    @Test
    void hasPendingStillMeansAnyNonRestoredJournal() {
        assertTrue(InventorySnapshotStore.hasPending(InventorySnapshotStore.State.ACTIVE));
        assertTrue(InventorySnapshotStore.hasPending(InventorySnapshotStore.State.PREPARED));
        assertTrue(InventorySnapshotStore.hasPending(InventorySnapshotStore.State.RESTORE_PENDING));
        assertTrue(InventorySnapshotStore.hasPending(InventorySnapshotStore.State.QUARANTINED));
        assertFalse(InventorySnapshotStore.hasPending(InventorySnapshotStore.State.RESTORED));
        assertFalse(InventorySnapshotStore.hasPending((InventorySnapshotStore.State) null));
    }
}
