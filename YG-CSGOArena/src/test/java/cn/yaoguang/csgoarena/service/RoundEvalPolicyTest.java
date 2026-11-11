package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RoundEvalPolicyTest {

    @Test
    void plantedBombKeepsTheFuseRunningThroughTWipe() {
        assertNull(RoundEvalPolicy.elimination(true, 0, 5));
    }

    @Test
    void plantedBombCtWipeAwardsTerrorists() {
        var ctWipe = RoundEvalPolicy.elimination(true, 4, 0);
        assertEquals(Team.T, ctWipe.winner());
        assertEquals(RoundEndReason.CT_ELIMINATED, ctWipe.reason());
        var bothDead = RoundEvalPolicy.elimination(true, 0, 0);
        assertEquals(Team.T, bothDead.winner());
    }

    @Test
    void explodeLingerIgnoresWipes() {
        assertNull(RoundEvalPolicy.elimination(false, true, 0, 4));
        assertNull(RoundEvalPolicy.elimination(false, true, 3, 0));
        assertNull(RoundEvalPolicy.elimination(true, true, 0, 0));
    }

    @Test
    void unplantedWipeEndsRound() {
        var ctWipe = RoundEvalPolicy.elimination(false, 2, 0);
        assertEquals(Team.T, ctWipe.winner());
        assertEquals(RoundEndReason.CT_ELIMINATED, ctWipe.reason());
        var tWipe = RoundEvalPolicy.elimination(false, 0, 3);
        assertEquals(Team.CT, tWipe.winner());
        assertEquals(RoundEndReason.T_ELIMINATED, tWipe.reason());
        assertNull(RoundEvalPolicy.elimination(false, 1, 1));
    }
}
