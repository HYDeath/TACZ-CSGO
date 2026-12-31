package cn.yaoguang.taczbridge.ballistics;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Per-player, per-gun-instance server authority for cadence and recoil bursts. */
public final class BallisticSessionStore {
    private static final long MIN_BURST_RESET_MS = 350L;
    private static final double INTERVAL_TOLERANCE = 0.92;
    /**
     * How far ahead of the server's own clock a player's accepted shots may run. The
     * cadence check above it uses the client's shot timestamps, which a modified client
     * can space out at will while sending the packets all at once; this budget, kept on
     * the server's receive clock, caps the sustained rate at the gun's cadence and only
     * forgives network jitter of up to this much.
     */
    static final long SERVER_CLOCK_LEAD_NANOS = 500_000_000L;
    /** Pass as {@code serverNowNanos} to skip the server-clock budget. */
    public static final long NO_SERVER_CLOCK = Long.MIN_VALUE;

    private final Map<Key, Session> sessions = new ConcurrentHashMap<>();
    /** Kept apart from {@link #sessions}: reload/weapon switch reset bursts, not the budget. */
    private final Map<Key, ServerClockBudget> budgets = new ConcurrentHashMap<>();
    /** When a gun that was put away may fire again. */
    private final Map<Key, Long> due = new ConcurrentHashMap<>();
    /** No gun waits longer than this for its next shot, so what is older can go. */
    private static final long DUE_NANOS = 15_000_000_000L;
    private final long serverSecret = new SecureRandom().nextLong();
    private final java.util.concurrent.atomic.AtomicLong started = new java.util.concurrent.atomic.AtomicLong();

    public Shot accept(UUID playerId, String instanceId, String gunId,
                       long nowNanos, long minimumIntervalMs) {
        return accept(playerId, instanceId, gunId, nowNanos, minimumIntervalMs, NO_SERVER_CLOCK);
    }

    /**
     * @param nowNanos       the shot time the client reported
     * @param serverNowNanos when the server received the shot ({@link System#nanoTime()}),
     *                       or {@link #NO_SERVER_CLOCK}
     */
    public Shot accept(UUID playerId, String instanceId, String gunId,
                       long nowNanos, long minimumIntervalMs, long serverNowNanos) {
        return accept(playerId, instanceId, gunId, nowNanos, minimumIntervalMs, serverNowNanos, 0L);
    }

    /**
     * @param earlyMs how much too early a single shot may come. The next one is still
     *                counted from the time this one was due, so the average rate stays.
     *                0 = the old rule, an interval that is a little shorter instead
     */
    public Shot accept(UUID playerId, String instanceId, String gunId,
                       long nowNanos, long minimumIntervalMs, long serverNowNanos, long earlyMs) {
        return accept(playerId, instanceId, gunId, nowNanos, minimumIntervalMs, serverNowNanos, earlyMs, null);
    }

    /** @param burst how the gun fires in bursts, null when it does not */
    public Shot accept(UUID playerId, String instanceId, String gunId,
                       long nowNanos, long minimumIntervalMs, long serverNowNanos, long earlyMs, Burst burst) {
        String stableGun = instanceId == null || instanceId.isBlank() ? gunId : instanceId;
        Key key = new Key(playerId, stableGun);
        Long kept = due.get(key);
        if (kept != null && nowNanos < kept - earlyMs * 1_000_000L) return null;
        Session session = sessions.computeIfAbsent(key,
                // A reload and a weapon switch start a new session, and that one must not miss like the last.
                ignored -> new Session(mix(serverSecret + started.incrementAndGet() * 0xBF58476D1CE4E5B9L)));
        synchronized (session) {
            long elapsedMs = session.lastAcceptedNanos == 0L ? Long.MAX_VALUE
                    : Math.max(0L, (nowNanos - session.lastAcceptedNanos) / 1_000_000L);
            long resetMs = Math.max(MIN_BURST_RESET_MS, minimumIntervalMs * 3L);

            long acceptedInterval = Math.max(1L,
                    earlyMs > 0L ? minimumIntervalMs : (long) Math.floor(minimumIntervalMs * INTERVAL_TOLERANCE));
            int round = 0;
            long owedMs = 0L;
            if (burst != null) {
                resetMs = Math.max(resetMs, burst.cycleMs());
                boolean goesOn = burst.planned()
                        ? nowNanos < session.burstStartNanos + (burst.cycleMs() - earlyMs) * 1_000_000L
                        : elapsedMs < Math.max(minimumIntervalMs, burst.gapMs() * 2L);
                if (goesOn) round = session.burstRound;
                acceptedInterval = Math.max(1L, burst.untilNext(round));
            }
            if (round == 0 && session.burstRound > 0) {
                // A burst that was broken off: its rounds take as long as single shots, so that gains nothing.
                long singleMs = Math.min(minimumIntervalMs, session.singleMs);
                owedMs = session.burstRound * Math.max(0L, singleMs - session.burstGapMs);
                session.nextAllowedNanos = Math.max(session.nextAllowedNanos,
                        session.burstStartNanos + session.burstRound * singleMs * 1_000_000L);
            }
            if (session.lastAcceptedNanos != 0L && elapsedMs < resetMs
                    && nowNanos < session.nextAllowedNanos - earlyMs * 1_000_000L) return null;
            if (serverNowNanos != NO_SERVER_CLOCK) {
                ServerClockBudget budget = budgets.computeIfAbsent(key, ignored -> new ServerClockBudget());
                synchronized (budget) {
                    if (!budget.tryCharge(serverNowNanos, (acceptedInterval + owedMs) * 1_000_000L)) return null;
                }
            }
            if (elapsedMs >= resetMs) session.resetBurst();
            if (kept != null) {
                session.nextAllowedNanos = Math.max(session.nextAllowedNanos, kept);
                due.remove(key);
            }

            int shotIndex = session.shotIndex++;
            session.lastAcceptedNanos = nowNanos;
            if (round == 0) session.burstStartNanos = Math.max(nowNanos, session.nextAllowedNanos);
            session.burstRound = burst == null ? 0 : (round + 1) % burst.shots();
            session.burstGapMs = burst == null ? 0L : burst.gapMs();
            session.singleMs = minimumIntervalMs;
            long intervalNanos = acceptedInterval * 1_000_000L;
            // A client that stood still for a moment fires the next round of a planned burst when it is due all the same.
            boolean onTime = burst != null && burst.planned() && round > 0;
            session.nextAllowedNanos = (onTime ? session.nextAllowedNanos : Math.max(nowNanos, session.nextAllowedNanos)) + intervalNanos;
            // Counted on over the bursts: else the first shot of a gun would miss to the same side every time.
            long shotSeed = mix(session.nonce + session.fired++ * 0x9E3779B97F4A7C15L);
            return new Shot(shotIndex, shotSeed, session.burstBias,
                    session.horizontalDrift, elapsedMs >= resetMs);
        }
    }

    /**
     * The inaccuracy earlier shots left behind when this shot leaves. Books the
     * share this shot adds for the next one.
     *
     * @param recoverySeconds recovery time after a number of shots in a row
     */
    public double chargeFirePenalty(UUID playerId, String instanceId, String gunId, long nowNanos,
                                    double perShot, java.util.function.IntToDoubleFunction recoverySeconds) {
        String stableGun = instanceId == null || instanceId.isBlank() ? gunId : instanceId;
        Session session = sessions.get(new Key(playerId, stableGun));
        if (session == null) return 0.0;
        synchronized (session) {
            double seconds = Math.max(0L, nowNanos - session.firePenaltyNanos) / 1.0e9;
            double left = cn.yaoguang.taczbridge.cs2data.Cs2Accuracy.decay(
                    session.firePenalty, seconds, recoverySeconds.applyAsDouble(session.shotIndex));
            session.firePenalty = left + Math.max(0.0, perShot);
            session.firePenaltyNanos = nowNanos;
            return left;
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

    /** The player puts a gun away: its burst is over, but it keeps the time of its next shot. */
    public void putAway(UUID playerId) {
        long[] newest = {Long.MIN_VALUE};
        sessions.forEach((key, session) -> {
            if (!key.playerId.equals(playerId)) return;
            synchronized (session) {
                // A burst that was broken off takes as long as single shots.
                long next = session.burstRound == 0 ? session.nextAllowedNanos
                        : Math.max(session.nextAllowedNanos, session.burstStartNanos + session.burstRound * session.singleMs * 1_000_000L);
                due.merge(key, next, Math::max);
                newest[0] = Math.max(newest[0], next);
            }
        });
        if (newest[0] != Long.MIN_VALUE) {
            due.entrySet().removeIf(old -> old.getKey().playerId.equals(playerId) && newest[0] - old.getValue() > DUE_NANOS);
        }
        sessions.keySet().removeIf(key -> key.playerId.equals(playerId));
    }

    /** Resets the player's bursts and the times of his next shots. The server-clock budget stays. */
    public void clearPlayer(UUID playerId) {
        due.keySet().removeIf(key -> key.playerId.equals(playerId));
        sessions.keySet().removeIf(key -> key.playerId.equals(playerId));
    }

    /** Forgets everything about the player (quit, death). */
    public void removePlayer(UUID playerId) {
        clearPlayer(playerId);
        budgets.keySet().removeIf(key -> key.playerId.equals(playerId));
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

    /** Leaky bucket on the server clock: each shot adds its interval, real time drains it. */
    private static final class ServerClockBudget {
        long debtNanos;
        long lastNanos;
        boolean started;

        boolean tryCharge(long nowNanos, long intervalNanos) {
            if (started) {
                long elapsed = nowNanos - lastNanos;
                if (elapsed > 0) debtNanos = Math.max(0L, debtNanos - elapsed);
            }
            started = true;
            lastNanos = nowNanos;
            if (debtNanos > SERVER_CLOCK_LEAD_NANOS) return false;
            debtNanos += intervalNanos;
            return true;
        }
    }

    private static final class Session {
        final long nonce;
        int shotIndex;
        long fired;
        long lastAcceptedNanos;
        double horizontalDrift;
        double burstBias;
        int burstGeneration;
        long nextAllowedNanos;
        /** Rounds of a burst that is not complete yet, and when it began. */
        int burstRound;
        long burstGapMs;
        long singleMs;
        long burstStartNanos;
        double firePenalty;
        long firePenaltyNanos;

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

    /**
     * Rounds per burst, time from round to round and from burst to burst.
     *
     * @param planned the client fires every round and the next burst at its time after the first round, however late
     *                the round before was; else each round is counted from the last
     */
    public record Burst(int shots, long gapMs, long cycleMs, boolean planned) {
        public Burst(int shots, long gapMs, long cycleMs) {
            this(shots, gapMs, cycleMs, false);
        }

        long untilNext(int round) {
            return round < shots - 1 ? gapMs : cycleMs - gapMs * (shots - 1);
        }
    }

    public record Shot(int shotIndex, long seed, double burstBias,
                       double horizontalDrift, boolean burstReset) {}
}
