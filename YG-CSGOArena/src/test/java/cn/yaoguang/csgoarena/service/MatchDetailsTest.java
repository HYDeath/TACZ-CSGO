package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.MatchDetailsSnapshot;
import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.economy.EconomyConfig;
import cn.yaoguang.csgoarena.economy.EconomyEventHandler;
import cn.yaoguang.csgoarena.economy.MatchEconomy;
import cn.yaoguang.csgoarena.shop.ShopCatalogPolicy;
import cn.yaoguang.csgoarena.shop.ShopEntry;
import cn.yaoguang.csgoarena.shop.WeaponCategory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchDetailsTest {
    private final EconomyConfig config = EconomyConfig.defaults();
    private final MatchEconomy economy = new MatchEconomy(config);
    private int number;

    private static Match match(int target) {
        return new Match("match", UUID.randomUUID(), MatchRules.competitive(target));
    }

    private void play(Match match, Team winner, RoundEndReason reason) {
        match.startNextRound("r" + ++number);
        match.beginHalfIfDue();
        match.currentRound().orElseThrow().startLive();
        match.currentRound().orElseThrow().end(winner, reason);
        match.recordCurrentRound();
    }

    private MatchDetailsSnapshot live(Match match, Team viewer) {
        match.startNextRound("r" + ++number);
        match.beginHalfIfDue();
        match.currentRound().orElseThrow().startLive();
        return MatchDetails.of(match, economy, viewer);
    }

    @Test
    void lossMoneyOfAnOrdinaryRound() {
        Match match = match(13);
        MatchDetailsSnapshot details = live(match, Team.T);
        assertEquals(1900, details.lossMoney());
        assertEquals(16000, details.maxMoney());
        assertEquals(20, details.buySeconds());
        assertEquals(115, details.roundSeconds());
        assertEquals(0, MatchDetails.of(match, economy, Team.SPECTATOR).lossMoney());
    }

    @Test
    void afterARoundTheMoneyAlreadyCountsIt() {
        Match match = match(13);
        play(match, Team.T, RoundEndReason.TEAM_ELIMINATED);
        MatchDetailsSnapshot details = MatchDetails.of(match, economy, Team.CT);
        assertEquals(config.lossBonusAtLevel(config.lossStreakStart() + 1), details.lossMoney());
    }

    @Test
    void noLossMoneyInTheLastRoundOfAHalf() {
        Match match = match(3);
        play(match, Team.T, RoundEndReason.TEAM_ELIMINATED);
        assertEquals(0, live(match, Team.T).lossMoney());
        assertEquals(0, MatchDetails.of(match, economy, Team.CT).lossMoney());
        match.currentRound().orElseThrow().end(Team.T, RoundEndReason.TEAM_ELIMINATED);
        match.recordCurrentRound();
        MatchDetailsSnapshot pause = MatchDetails.of(match, economy, Team.T);
        assertEquals(0, pause.lossMoney());
    }

    @Test
    void noLossMoneyForTheTeamThatWouldLoseTheMatch() {
        Match match = match(4);
        play(match, Team.T, RoundEndReason.TEAM_ELIMINATED);
        play(match, Team.T, RoundEndReason.TEAM_ELIMINATED);
        play(match, Team.T, RoundEndReason.TEAM_ELIMINATED);
        // The sides changed: the team with three wins is CT now.
        play(match, Team.T, RoundEndReason.TEAM_ELIMINATED);
        assertEquals(0, live(match, Team.T).lossMoney());
        assertEquals(true, MatchDetails.of(match, economy, Team.CT).lossMoney() > 0);
    }

    @Test
    void killRewardsAreWhatAKillPays() {
        EconomyConfig cfg = EconomyConfig.defaults();
        List<ShopEntry> list = List.of(entry("cs2_wt:ssg08", WeaponCategory.SNIPER), entry("x27:zeusx27", WeaponCategory.GEAR),
                entry("cs2knife:karambit", WeaponCategory.KNIFE), entry("cs2:he_grenade", WeaponCategory.GRENADE));
        assertEquals(Map.of("cs2_wt:ssg08", 300, "x27:zeusx27", 100, "cs2knife:karambit", 1500),
                EconomyEventHandler.killRewards(list, cfg, ShopCatalogPolicy::guessCategory));
    }

    private static ShopEntry entry(String id, WeaponCategory category) {
        return new ShopEntry(id, id, 0, category, null, ShopCatalogPolicy.deliveryFor(category, id), 0);
    }
}
