package cn.yaoguang.taczbridge.ballistics;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Per-player, per-gun-instance server authority for cadence and recoil bursts. */
public final class BallisticSessionStore {
    private static final long MIN_BURST_RESET_MS = 350L;
    private static final double INTERVAL_TOLERANCE = 0.92;

    private final Map<Key, Session> sessions = new ConcurrentHashMap<>();
    private final long serverSecret = new SecureRandom().nextLong();

    public Shot accept(UUID playerId, String instanceId, String gunId,
                       long nowNanos, long minimumIntervalMs) {
        String stableGun = instanceId == null || instanceId.isBlank() ? gunId : instanceId;
        Key key = new Key(playerId, stableGun);
        Session session = sessions.computeIfAbsent(key,
                ignored -> new Session(mix(serverSecret ^ playerId.getMostSignificantBits()
                        ^ stableGun.hashCode())));
        synchronized (session) {
            long elapsedMs = session.lastAcceptedNanos == 0L ? Long.MAX_VALUE
                    : Math.max(0L, (nowNanos - session.lastAcceptedNanos) / 1_000_000L);
            long resetMs = Math.max(MIN_BURST_RESET_MS, minimumIntervalMs * 3L);
            if (elapsedMs >= resetMs) session.resetBurst();

            long acceptedInterval = Math.max(1L,
                    (long) Math.floor(minimumIntervalMs * INTERVAL_TOLERANCE));
            if (session.lastAcceptedNanos != 0L && nowNanos < session.nextAllowedNanos) return null;

            int shotIndex = session.shotIndex++;
            session.lastAcceptedNanos = nowNanos;
            long intervalNanos = acceptedInterval * 1_000_000L;
            session.nextAllowedNanos = Math.max(nowNanos, session.nextAllowedNanos) + intervalNanos;
            long shotSeed = mix(session.nonce + shotIndex * 0x9E3779B97F4A7C15L);
            return new Shot(shotIndex, shotSeed, session.burstBias,
                    session.horizontalDrift, elapsedMs >= resetMs);
        }
    }

    public void updateHorizontalDrift(UUID playerId, String instanceId, String gunId, double drift) {
        String stableGun = instanceId == null || instanceId.isBlank() ? gunId : instanceId;
        Session session = sessions.get(new Key(playerId, stableGun));
        if (session == null) return;
        synchronized (session) {
            session.horizontalDrift = clamp(drift, -1.0, 1.0);
        }
    }

    public void clearPlayer(UUID playerId) {
        sessions.keySet().removeIf(key -> key.playerId.equals(playerId));
    }

    private static long mix(long value) {
        value ^= value >>> 30;
        value *= 0xBF58476D1CE4E5B9L;
        value ^= value >>> 27;
        value *= 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }

    private static double unit(long value) {
        return ((mix(value) >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record Key(UUID playerId, String stableGun) {}

    private static final class Session {
        final long nonce;
        int shotIndex;
        long lastAcceptedNanos;
        double horizontalDrift;
        double burstBias;
        int burstGeneration;
        long nextAllowedNanos;

        Session(long nonce) {
            this.nonce = nonce;
            resetBurst();
        }

        void resetBurst() {
            shotIndex = 0;
            horizontalDrift = 0.0;
            nextAllowedNanos = 0L;
            burstBias = unit(nonce + ++burstGeneration * 0xD1B54A32D192ED03L) * 0.35;
        }
    }

    public record Shot(int shotIndex, long seed, double burstBias,
                       double horizontalDrift, boolean burstReset) {}
}
