package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.BombObjective;
import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LingerPlantPolicyTest {

    @Test
    void liveRoundAllowsPlantWhileCarrierStillHoldsTheBomb() {
        assertTrue(LingerPlantPolicy.plantable(RoundPhase.LIVE, null, BombObjective.State.CARRIED));
        assertTrue(LingerPlantPolicy.plantable(RoundPhase.LIVE, null, null));
        assertFalse(LingerPlantPolicy.plantable(RoundPhase.LIVE, null, BombObjective.State.PLANTED));
        assertFalse(LingerPlantPolicy.skipFuse(RoundPhase.LIVE));
    }

    @Test
    void decidedRoundCannotPlantOrPay() {
        assertFalse(LingerPlantPolicy.plantable(
                RoundPhase.ENDED, RoundEndReason.CT_ELIMINATED, BombObjective.State.CARRIED));
        assertFalse(LingerPlantPolicy.awardPlant(RoundPhase.ENDED, RoundEndReason.CT_ELIMINATED));
        assertTrue(LingerPlantPolicy.skipFuse(RoundPhase.ENDED));
        assertFalse(LingerPlantPolicy.plantable(
                RoundPhase.ENDED, RoundEndReason.CT_ELIMINATED, BombObjective.State.PLANTED));
        assertFalse(LingerPlantPolicy.plantable(
                RoundPhase.ENDED, RoundEndReason.T_ELIMINATED, BombObjective.State.CARRIED));
        assertFalse(LingerPlantPolicy.plantable(
                RoundPhase.ENDED, RoundEndReason.BOMB_EXPLODED, BombObjective.State.CARRIED));
        assertFalse(LingerPlantPolicy.plantable(
                RoundPhase.FREEZE, RoundEndReason.CT_ELIMINATED, BombObjective.State.CARRIED));
        assertTrue(LingerPlantPolicy.awardPlant(RoundPhase.LIVE, null));
    }
}
