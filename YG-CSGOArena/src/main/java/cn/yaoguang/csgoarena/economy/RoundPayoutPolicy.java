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

    public static int lossBonus(EconomyConfig cfg, int consecutiveLosses, Team team,
                                Team winner, boolean bombPlanted) {
        if (cfg == null) return 0;
        int bonus = cfg.loserBonus(consecutiveLosses);
        if (winner != null && team == Team.T && team != winner && bombPlanted) {
            bonus += cfg.plantLossBonus();
        }
        return bonus;
    }
}
