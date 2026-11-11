package cn.yaoguang.csgoarena.service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Marks victims of the planted C4 so death handling can show {@code C4炸死}. */
public final class C4KillCredit {
    private static final Map<UUID, Long> MARKS = new ConcurrentHashMap<>();
    private static final long TTL_MS = 5_000L;

    private C4KillCredit() {
    }

    public static void mark(UUID playerId) {
        if (playerId != null) MARKS.put(playerId, System.currentTimeMillis());
    }

    public static boolean consume(UUID playerId) {
        if (playerId == null) return false;
        Long at = MARKS.remove(playerId);
        return at != null && System.currentTimeMillis() - at <= TTL_MS;
    }
}
