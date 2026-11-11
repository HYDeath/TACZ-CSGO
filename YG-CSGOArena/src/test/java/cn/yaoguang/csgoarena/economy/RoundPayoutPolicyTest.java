package cn.yaoguang.csgoarena.economy;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RoundPayoutPolicyTest {

    @Test
    void eliminationAndTimeWinsPay3250ObjectivePays3500() {
        EconomyConfig cfg = EconomyConfig.defaults();
        assertEquals(3250, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.CT_ELIMINATED));
        assertEquals(3250, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.T_ELIMINATED));
        assertEquals(3250, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.TIME_EXPIRED));
        assertEquals(3500, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.BOMB_EXPLODED));
        assertEquals(3500, RoundPayoutPolicy.winBonus(cfg, RoundEndReason.BOMB_DEFUSED));
    }

    @Test
    void terroristsGetPlantConsolationOnlyOnALostPlantedRound() {
        EconomyConfig cfg = EconomyConfig.defaults();
        assertEquals(2000, RoundPayoutPolicy.lossBonus(cfg, 1, Team.T, Team.CT, true));
        assertEquals(1400, RoundPayoutPolicy.lossBonus(cfg, 1, Team.T, Team.CT, false));
        assertEquals(1400, RoundPayoutPolicy.lossBonus(cfg, 1, Team.CT, Team.T, true));
        assertEquals(1400, RoundPayoutPolicy.lossBonus(cfg, 1, Team.T, Team.T, true));
    }
}
