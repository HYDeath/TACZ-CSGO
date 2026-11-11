package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.BombObjective;
import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.RoundPhase;

/**
 * Plant is live-round only. A decided CT wipe must not plant or pay the $300.
 */
public final class LingerPlantPolicy {
    private LingerPlantPolicy() {}

    public static boolean plantable(RoundPhase phase, RoundEndReason endReason, BombObjective.State bombState) {
        if (!carrierReady(bombState)) return false;
        return phase == RoundPhase.LIVE && endReason == null;
    }

    public static boolean skipFuse(RoundPhase phase) {
        return phase == RoundPhase.ENDED;
    }

    public static boolean awardPlant(RoundPhase phase, RoundEndReason endReason) {
        return phase == RoundPhase.LIVE && endReason == null;
    }

    private static boolean carrierReady(BombObjective.State state) {
        return state == null
                || state == BombObjective.State.CARRIED
                || state == BombObjective.State.DROPPED
                || state == BombObjective.State.PLANTING;
    }
}
