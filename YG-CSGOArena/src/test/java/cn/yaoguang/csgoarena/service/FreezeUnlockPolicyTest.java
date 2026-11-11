package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundPhase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FreezeUnlockPolicyTest {

    @Test
    void onlyAliveFreezeKeepsWalkLock() {
        assertTrue(FreezeUnlockPolicy.shouldFreeze(true, RoundPhase.FREEZE));
        assertFalse(FreezeUnlockPolicy.shouldFreeze(false, RoundPhase.FREEZE));
        assertFalse(FreezeUnlockPolicy.shouldFreeze(true, RoundPhase.LIVE));
        assertFalse(FreezeUnlockPolicy.shouldFreeze(true, RoundPhase.ENDED));
        assertFalse(FreezeUnlockPolicy.shouldFreeze(true, null));
    }
}
