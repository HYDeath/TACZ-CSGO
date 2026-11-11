package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.domain.EligibilitySnapshot;
import cn.yaoguang.taczprotect.domain.GunEligibilityRecord;
import cn.yaoguang.taczprotect.domain.ModStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EligibilitySnapshotTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void replacesLoadedRecordsAndEvaluatesImmutableStates() {
        var id = UUID.randomUUID();
        var snapshot = new EligibilitySnapshot();
        snapshot.replaceAll(List.of(
                new GunEligibilityRecord(id, ModStatus.UNKNOWN, NOW.plusSeconds(60), false, "key", NOW),
                new GunEligibilityRecord(UUID.randomUUID(), ModStatus.UNKNOWN, NOW.plusSeconds(60), true, "paused", NOW)
        ));
        assertTrue(snapshot.isActive(id, NOW));
        assertFalse(snapshot.isActive(UUID.randomUUID(), NOW));
        assertEquals(2, snapshot.size());
    }

    @Test
    void expiredAndPausedRecordsAreNotActive() {
        var id = UUID.randomUUID();
        var snapshot = new EligibilitySnapshot();
        snapshot.put(new GunEligibilityRecord(id, ModStatus.UNKNOWN, NOW, false, "expired", NOW));
        assertFalse(snapshot.isActive(id, NOW));
        snapshot.put(new GunEligibilityRecord(id, ModStatus.UNKNOWN, NOW.plusSeconds(60), true, "paused", NOW));
        assertFalse(snapshot.isActive(id, NOW));
    }
}
