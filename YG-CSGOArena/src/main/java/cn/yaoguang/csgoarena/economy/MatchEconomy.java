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


    private final EconomyConfig cfg;
    /**
     * CS2 loss-bonus level per team: starts each half at {@link EconomyConfig#lossStreakStart()},
     * goes up one on a loss and down one on a win (updated in distributeRoundStart).
     */
    private final Map<Team, Integer> lossLevels = new ConcurrentHashMap<>();
    /** Rounds of this half in a row in which a side had fewer players than the other. */
    private final Map<Team, Integer> shortRounds = new ConcurrentHashMap<>();
    /** What everybody had when this half began. Whoever comes into it later begins with as much. */
    private volatile int halfMoney;
    private final ConcurrentHashMap<UUID, AtomicInteger> wallets = new ConcurrentHashMap<>();

    public MatchEconomy(EconomyConfig cfg) {
        this.cfg = cfg;
        halfMoney = cfg.startMoneyFirstRound();
        lossLevels.put(Team.T,  cfg.lossStreakStart());
        lossLevels.put(Team.CT, cfg.lossStreakStart());
    }

    /** Current loss-bonus level of a team (0 = the next loss pays the lowest bonus). */
    public int lossLevel(Team team) {
        return lossLevels.getOrDefault(team, cfg.lossStreakStart());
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

    /** A round has been played to its end by so many players on each side. */
    public void roundPlayed(long terrorists, long counterTerrorists) {
        shortRounds.merge(Team.T, 1, (rounds, one) -> rounds + one);
        shortRounds.merge(Team.CT, 1, (rounds, one) -> rounds + one);
        if (terrorists >= counterTerrorists) shortRounds.remove(Team.T);
        if (counterTerrorists >= terrorists) shortRounds.remove(Team.CT);
    }

    /** What everybody of this side gets for the last round because the side is short of players. */
    public int shorthandedBonus(Team side) {
        return RoundPayoutPolicy.shorthandedBonus(cfg, shortRounds.getOrDefault(side, 0));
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
        distributeRoundStart(session, lastWinner, lastReason, bombPlanted, java.util.Set.of());
    }

    /**
     * @param survivors players who were alive when the previous round ended
     */
    public void distributeRoundStart(RoomSession session, Team lastWinner,
                                     RoundEndReason lastReason, boolean bombPlanted,
                                     java.util.Set<UUID> survivors) {
        boolean firstRound = (lastWinner == null);
        // The loss is paid at the level the team had going into it; the level moves afterwards.
        Map<Team, Integer> paidLevels = Map.of(Team.T, lossLevel(Team.T), Team.CT, lossLevel(Team.CT));

        session.participants().forEach((uuid, participant) -> {
            // Also for somebody who is away: after a warm-up his wallet is not there yet.
            if (firstRound) register(uuid, cfg.startMoneyFirstRound());
            if (participant.disconnected()) return;
            Team team = participant.team();
            if (firstRound) return;
            if (team == Team.T || team == Team.CT) {
                register(uuid, halfMoney);
                int bonus = (team == lastWinner)
                        ? RoundPayoutPolicy.winBonus(cfg, lastReason)
                        : RoundPayoutPolicy.lossBonus(cfg, paidLevels.get(team), team, lastWinner,
                        bombPlanted, lastReason, survivors != null && survivors.contains(uuid));
                add(uuid, bonus + shorthandedBonus(team));
            }
        });

        if (!firstRound) {
            for (Team t : new Team[]{Team.T, Team.CT}) {
                lossLevels.put(t, RoundPayoutPolicy.nextLossLevel(cfg, lossLevel(t), t == lastWinner));
            }
        }
    }

    /**
     * Halftime / overtime side-switch: every wallet returns to {@code startMoney}
     * and both loss streaks reset. Call instead of {@link #distributeRoundStart}
     * on the swap freeze — CS2 does not pay the previous half's win/loss bonus
     * after the wipe. Players who are away are reset as well: leaving over the
     * change of sides must not save the money of the old half.
     */
    public void resetForHalf(RoomSession session, int startMoney) {
        lossLevels.put(Team.T, cfg.lossStreakStart());
        lossLevels.put(Team.CT, cfg.lossStreakStart());
        shortRounds.clear();
        int money = clamp(startMoney);
        halfMoney = money;
        wallets.values().forEach(wallet -> wallet.set(money));
        session.participants().forEach((uuid, participant) -> {
            if (participant.team() == Team.SPECTATOR) return;
            wallets.computeIfAbsent(uuid, id -> new AtomicInteger()).set(money);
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

    /** Kill reward for one weapon; see {@link EconomyConfig#killBonusFor(WeaponCategory, String)}. */
    public int awardKill(UUID killerId, WeaponCategory category, String weaponId) {
        return add(killerId, cfg.killBonusFor(category, weaponId));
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
