package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.BombObjective;
import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.MatchDetailsSnapshot;
import cn.yaoguang.csgoarena.domain.MatchState;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.Round;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.economy.EconomyConfig;
import cn.yaoguang.csgoarena.economy.MatchEconomy;
import cn.yaoguang.csgoarena.economy.RoundPayoutPolicy;

/** Builds {@link MatchDetailsSnapshot} from a running match. */
public final class MatchDetails {
    private MatchDetails() {}

    /** @param viewer the side of the receiver, SPECTATOR for somebody who only watches */
    public static MatchDetailsSnapshot of(Match match, MatchEconomy economy, Team viewer) {
        var rules = match.rules();
        boolean mark = rules.on(RoomRule.HIT_MARKER);
        // The shop is open until the warm-up is over, and no money of it stays.
        if (match.warmup()) return new MatchDetailsSnapshot(0, economy == null ? 0 : economy.maxBalance(), rules.value(RoomRule.WARMUP), rules.value(RoomRule.WARMUP), mark);
        if (rules.mode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) {
            return new MatchDetailsSnapshot(0, 0, 0, rules.value(RoomRule.ROUND_TIME), mark);
        }
        int lossMoney = 0;
        int maxMoney = 0;
        if (economy != null) {
            EconomyConfig cfg = economy.config();
            Round round = match.currentRound().orElse(null);
            // Decided but not paid yet: the wallets and loss levels only move when the next round starts.
            Team unpaid = round != null && round.phase() == RoundPhase.ENDED ? round.winner().orElse(null) : null;
            boolean reset = unpaid != null && match.state() != MatchState.FINISHED && match.halfStartDue();
            maxMoney = economy.maxBalance();
            if ((viewer == Team.T || viewer == Team.CT) && !reset && match.moneyCarriesOverIfLost(viewer)) {
                boolean planted = unpaid == null && round != null
                        && round.bomb().map(BombObjective::countsAsPlantedForEconomy).orElse(false);
                int level = economy.lossLevel(viewer);
                lossMoney = RoundPayoutPolicy.lossBonus(cfg,
                        unpaid == null ? level : RoundPayoutPolicy.nextLossLevel(cfg, level, viewer == unpaid),
                        viewer, viewer == Team.T ? Team.CT : Team.T, planted);
            }
        }
        return new MatchDetailsSnapshot(lossMoney, maxMoney, rules.value(RoomRule.BUY_TIME), rules.value(RoomRule.ROUND_TIME), mark);
    }
}
