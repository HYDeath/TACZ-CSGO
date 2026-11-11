package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.service.CombatActionService.ActionType;

/**
 * After a round is decided (C4 explode, time expire, elim) players still fight
 * through the linger. Only freeze-time locks guns.
 */
public final class PostRoundCombatPolicy {
    private PostRoundCombatPolicy() {
    }

    public static boolean combatLive(RoomState state, RoundPhase phase) {
        if (phase == RoundPhase.FREEZE) return false;
        return state == RoomState.LIVE || state == RoomState.ROUND_END;
    }

    public static boolean allowAfterRoundDecided(ActionType type) {
        return type != ActionType.BOMB_DEFUSE && type != ActionType.BOMB_PLANT;
    }
}
