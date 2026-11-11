package cn.yaoguang.taczbridge.movement;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Last-known CSGO walk key from the Fabric client. Heartbeat expires after 3s. */
public final class WalkState {
    private static final long TTL_MS = 3_000L;

    private record Record(boolean walking, long updatedAtMs) {}

    private final Map<UUID, Record> states = new ConcurrentHashMap<>();

    public void set(UUID playerId, boolean walking) {
        if (playerId == null) return;
        states.put(playerId, new Record(walking, System.currentTimeMillis()));
    }

    public boolean isWalking(UUID playerId) {
        if (playerId == null) return false;
        Record record = states.get(playerId);
        if (record == null || !record.walking()) return false;
        return System.currentTimeMillis() - record.updatedAtMs() < TTL_MS;
    }

    public void clear(UUID playerId) {
        if (playerId != null) states.remove(playerId);
    }

    public void clearAll() {
        states.clear();
    }
}
