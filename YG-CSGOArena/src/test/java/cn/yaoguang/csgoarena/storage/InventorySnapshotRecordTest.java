package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.storage.InventorySnapshotStore.RecoveryRecord;
import cn.yaoguang.csgoarena.storage.InventorySnapshotStore.Snapshot;
import cn.yaoguang.csgoarena.storage.InventorySnapshotStore.State;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** completeRestore must be idempotent: retries may not move the archive target. */
class InventorySnapshotRecordTest {

    // Bukkit-typed fields stay null so the test runs without a Bukkit runtime;
    // withState only touches state and timestamps.
    private static RecoveryRecord record(State state) {
        Snapshot snapshot = new Snapshot(UUID.randomUUID(), null,
                null, null, null, 20.0, 20.0, 20, 5.0f, 0, 0.0f,
                null, List.of(), false, false, 0);
        long now = System.currentTimeMillis();
        return new RecoveryRecord(UUID.randomUUID(), "match", "op", state, snapshot, now, now, 0L, "", "");
    }

    @Test
    void foreignOwnerSurvivesStateChange() {
        Snapshot snapshot = new Snapshot(UUID.randomUUID(), null,
                null, null, null, 20.0, 20.0, 20, 5.0f, 0, 0.0f,
                null, List.of(), false, false, 0);
        long now = System.currentTimeMillis();
        RecoveryRecord record = new RecoveryRecord(UUID.randomUUID(), "match", "op",
                State.PREPARED, snapshot, now, now, 0L, "", "Duels");
        assertTrue(record.foreignOwned());
        assertEquals("Duels", record.withState(State.ACTIVE).foreignOwner());
    }

    @Test
    void firstRestoredTransitionStampsCompletedAt() {
        RecoveryRecord restored = record(State.RESTORE_PENDING).withState(State.RESTORED);
        assertTrue(restored.completedAt() > 0);
    }

    @Test
    void repeatRestoredTransitionKeepsOriginalCompletedAt() throws InterruptedException {
        RecoveryRecord first = record(State.RESTORE_PENDING).withState(State.RESTORED);
        Thread.sleep(5L);
        RecoveryRecord second = first.withState(State.RESTORED);
        assertEquals(first.completedAt(), second.completedAt(),
                "archive retry must reuse the original completedAt so the history filename is stable");
    }

    @Test
    void nonRestoredTransitionsNeverStampCompletedAt() {
        assertEquals(0L, record(State.PREPARED).withState(State.ACTIVE).completedAt());
        assertEquals(0L, record(State.ACTIVE).withState(State.RESTORE_PENDING).completedAt());
    }
}
