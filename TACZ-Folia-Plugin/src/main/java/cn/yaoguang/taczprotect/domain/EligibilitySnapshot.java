package cn.yaoguang.taczprotect.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public final class EligibilitySnapshot {
    private final AtomicReference<Map<UUID, GunEligibilityRecord>> records = new AtomicReference<>(Map.of());
    private final Object writeLock = new Object();

    public void replaceAll(Collection<GunEligibilityRecord> loadedRecords) {
        var next = new java.util.HashMap<UUID, GunEligibilityRecord>();
        for (var record : loadedRecords) {
            next.put(record.playerId(), record);
        }
        records.set(Map.copyOf(next));
    }

    public void put(GunEligibilityRecord record) {
        records.updateAndGet(current -> {
            var next = new java.util.HashMap<>(current);
            next.put(record.playerId(), record);
            return Map.copyOf(next);
        });
    }

    /**
     * Runs a storage write that returns the committed record and publishes it, as one step.
     * Writers are serialized so the snapshot can never be overwritten by an older record whose
     * transaction committed first but whose {@link #put} ran last.
     */
    public GunEligibilityRecord write(Supplier<GunEligibilityRecord> committedWrite) {
        synchronized (writeLock) {
            GunEligibilityRecord record = committedWrite.get();
            put(record);
            return record;
        }
    }

    public boolean isActive(UUID playerId, Instant now) {
        var record = records.get().get(playerId);
        return record != null && record.isActive(now);
    }

    public GunEligibilityRecord find(UUID playerId) {
        return records.get().get(playerId);
    }

    public int size() {
        return records.get().size();
    }
}
