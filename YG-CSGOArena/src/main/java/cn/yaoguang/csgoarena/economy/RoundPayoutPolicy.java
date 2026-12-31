package cn.yaoguang.csgoarena.economy;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.Team;

/**
 * CS2 round-start team payouts. Personal plant/defuse $300 is awarded at the
 * action, not here.
 */
public final class RoundPayoutPolicy {
    private RoundPayoutPolicy() {}

    public static int winBonus(EconomyConfig cfg, RoundEndReason reason) {
        if (cfg == null) return 0;
        if (reason == RoundEndReason.BOMB_EXPLODED || reason == RoundEndReason.BOMB_DEFUSED) {
            return cfg.objectiveWinBonus();
        }
        return cfg.roundWinBonus();
    }

    public static int lossBonus(EconomyConfig cfg, int lossLevel, Team team,
                                Team winner, boolean bombPlanted) {
        return lossBonus(cfg, lossLevel, team, winner, bombPlanted, null, false);
    }

    /**
     * @param lossLevel the team's loss-bonus level before this loss is counted
     * @param survived  whether this player was alive when the round ended
     */
    public static int lossBonus(EconomyConfig cfg, int lossLevel, Team team, Team winner,
                                boolean bombPlanted, RoundEndReason reason, boolean survived) {
        if (cfg == null) return 0;
        // A terrorist who runs the clock out without planting and stays alive is paid nothing.
        if (team == Team.T && reason == RoundEndReason.TIME_EXPIRED && survived && !bombPlanted) return 0;
        int bonus = cfg.lossBonusAtLevel(lossLevel);
        if (winner != null && team == Team.T && team != winner && bombPlanted) {
            bonus += cfg.plantLossBonus();
        }
        return bonus;
    }

    /** mp_shorthanded_cash_bonus_round_delay: rounds a team has to have been short of players before one that is paid. */
    static final int SHORTHANDED_DELAY = 2;

    /**
     * cash_team_bonus_shorthanded, for a won round as well as for a lost one.
     *
     * @param rounds rounds of the half in a row, with the last one, in which the team had fewer players than the other
     */
    public static int shorthandedBonus(EconomyConfig cfg, int rounds) {
        return cfg == null || rounds <= SHORTHANDED_DELAY ? 0 : cfg.shorthandedBonus();
    }

    /** Loss-bonus level after a round: one up on a loss, one down on a win. */
    public static int nextLossLevel(EconomyConfig cfg, int level, boolean won) {
        int max = cfg == null ? 4 : cfg.maxLossLevel();
        return Math.max(0, Math.min(max, won ? level - 1 : level + 1));
    }
}
