package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundEndBombClearPolicyTest {

    @Test
    void ctWipeWithPlantedBombKeepsFuseUntilNextFreeze() {
        assertFalse(RoundEndBombClearPolicy.clearOnFinish(
                RoundEndReason.CT_ELIMINATED, true, true));
    }

    @Test
    void otherRoundEndsStillClearImmediately() {
        assertTrue(RoundEndBombClearPolicy.clearOnFinish(
                RoundEndReason.T_ELIMINATED, false, false));
        assertTrue(RoundEndBombClearPolicy.clearOnFinish(
                RoundEndReason.BOMB_EXPLODED, true, true));
        assertTrue(RoundEndBombClearPolicy.clearOnFinish(
                RoundEndReason.BOMB_DEFUSED, true, false));
        assertTrue(RoundEndBombClearPolicy.clearOnFinish(
                RoundEndReason.CT_ELIMINATED, false, false));
        assertTrue(RoundEndBombClearPolicy.clearOnFinish(
                RoundEndReason.CT_ELIMINATED, true, false));
    }
}
