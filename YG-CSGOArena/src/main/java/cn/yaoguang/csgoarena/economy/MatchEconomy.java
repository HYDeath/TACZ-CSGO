package cn.yaoguang.csgoarena.economy;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.csgoarena.shop.WeaponCategory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-match, per-player economy wallets.
 *
 * <p>Completely independent of Vault — this money exists only inside one match
 * and is discarded when the match ends.
 *
 * <p>Thread rule: atomic wallet operations are safe from any thread; however
 * {@link #distributeRoundStart} must be called on the GlobalScheduler thread
 * so it can iterate participants safely.
 */
public final class MatchEconomy {

    /** CS2 overtime half start money. Regulation half reset uses {@link EconomyConfig#startMoneyFirstRound()}. */
    public static final int OVERTIME_START_MONEY = 10_000;

    private final EconomyConfig cfg;
    /** Consecutive losses per team since their last win (updated in distributeRoundStart). */
    private final Map<Team, Integer> consecutiveLosses = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, AtomicInteger> wallets = new ConcurrentHashMap<>();

    public MatchEconomy(EconomyConfig cfg) {
        this.cfg = cfg;
        consecutiveLosses.put(Team.T,  0);
        consecutiveLosses.put(Team.CT, 0);
    }

    // ── Wallet access ─────────────────────────────────────────────────────────

    /** Returns current balance; 0 if player not yet registered. */
    public int balance(UUID playerId) {
        AtomicInteger w = wallets.get(playerId);
        return w == null ? 0 : w.get();
    }

    /** Ensures the player has a wallet at {@code initialMoney}; idempotent. */
    public void register(UUID playerId, int initialMoney) {
        wallets.putIfAbsent(playerId, new AtomicInteger(clamp(initialMoney)));
    }

    /**
     * Adds (positive) or subtracts (negative) money; result clamped to [0, max].
     *
     * @return the new balance
     */
    public int add(UUID playerId, int delta) {
        AtomicInteger w = wallets.computeIfAbsent(playerId, k -> new AtomicInteger(0));
        return w.updateAndGet(cur -> clamp(cur + delta));
    }

    /**
     * Attempts to deduct {@code amount} from the player's wallet.
     *
     * @return {@code true} if the balance was sufficient and the deduction succeeded
     */
    public boolean deduct(UUID playerId, int amount) {
        AtomicInteger w = wallets.get(playerId);
        if (w == null || amount < 0) return false;
        boolean[] ok = {false};
        w.updateAndGet(cur -> {
            if (cur >= amount) { ok[0] = true; return cur - amount; }
            return cur;
        });
        return ok[0];
    }

    // ── Round-start distribution ──────────────────────────────────────────────

    /**
     * Distributes round-start bonuses for all participants.
     * Call this at the top of every freeze phase, <em>before</em> the new round object is created.
     *
     * @param session     the current room session
     * @param lastWinner  team that won the previous round, or {@code null} on round 1
     * @param lastReason  why that round ended
     * @param bombPlanted whether C4 was planted in that round
     */
    public void distributeRoundStart(RoomSession session, Team lastWinner,
                                     RoundEndReason lastReason, boolean bombPlanted) {
        boolean firstRound = (lastWinner == null);

        if (!firstRound) {
            // Update consecutive-loss counters first, then distribute
            for (Team t : Team.values()) {
                if (t == lastWinner) {
                    consecutiveLosses.put(t, 0);
                } else {
                    consecutiveLosses.merge(t, 1, Integer::sum);
                }
            }
        }

        session.participants().forEach((uuid, participant) -> {
            if (participant.disconnected()) return;
            Team team = participant.team();
            if (firstRound) {
                register(uuid, cfg.startMoneyFirstRound());
            } else {
                int bonus = (team == lastWinner)
                        ? RoundPayoutPolicy.winBonus(cfg, lastReason)
                        : RoundPayoutPolicy.lossBonus(cfg,
                        consecutiveLosses.getOrDefault(team, 1), team, lastWinner, bombPlanted);
                add(uuid, bonus);
            }
        });
    }

    /**
     * Halftime / overtime side-switch: every wallet returns to {@code startMoney}
     * and both loss streaks reset. Call instead of {@link #distributeRoundStart}
     * on the swap freeze — CS2 does not pay the previous half's win/loss bonus
     * after the wipe.
     */
    public void resetForHalf(RoomSession session, int startMoney) {
        consecutiveLosses.put(Team.T, 0);
        consecutiveLosses.put(Team.CT, 0);
        int money = clamp(startMoney);
        session.participants().forEach((uuid, participant) -> {
            if (participant.disconnected() || participant.team() == Team.SPECTATOR) return;
            wallets.put(uuid, new AtomicInteger(money));
        });
    }

    // ── Event rewards / penalties ─────────────────────────────────────────────

    /** @return new balance of the planting player */
    public int awardBombPlant(UUID playerId) {
        return add(playerId, cfg.bombPlantBonus());
    }

    /** @return new balance of the defusing player */
    public int awardBombDefuse(UUID playerId) {
        return add(playerId, cfg.bombDefuseBonus());
    }

    /**
     * @param category weapon category of the killing weapon
     * @return new balance of the killer
     */
    public int awardKill(UUID killerId, WeaponCategory category) {
        return add(killerId, cfg.killBonusFor(category));
    }

    /**
     * Penalizes a team-killer; deducts {@code teamKillPenalty} from their wallet.
     *
     * @return new balance of the penalized player
     */
    public int penalizeTK(UUID shooterId) {
        return add(shooterId, -cfg.teamKillPenalty());
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    /** Exposes the config for balance display in the buy menu. */
    public EconomyConfig config() { return cfg; }

    /** Max money cap from config (convenience for GUI display). */
    public int maxBalance() { return cfg.maxMoney(); }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private int clamp(int value) {
        return Math.max(0, Math.min(cfg.maxMoney(), value));
    }
}
