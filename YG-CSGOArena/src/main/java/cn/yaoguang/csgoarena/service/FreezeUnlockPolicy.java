package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundPhase;

/** Walk-speed freeze is only for an alive combatant during FREEZE. */
public final class FreezeUnlockPolicy {
    private FreezeUnlockPolicy() {
    }

    public static boolean shouldFreeze(boolean aliveInRound, RoundPhase phase) {
        return aliveInRound && phase == RoundPhase.FREEZE;
    }
}
