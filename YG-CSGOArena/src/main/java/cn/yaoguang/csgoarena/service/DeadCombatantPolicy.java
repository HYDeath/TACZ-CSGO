package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.service.CombatActionService.ActionType;

/**
 * Dead T/CT keep their team and knife for the next freeze, but they cannot
 * deal damage or throw while attached as a round spectator.
 */
public final class DeadCombatantPolicy {
    private DeadCombatantPolicy() {
    }

    public static boolean denyAction(boolean alive, ActionType type) {
        if (alive || type == null) {
            return false;
        }
        return type == ActionType.GUN_FIRE
                || type == ActionType.GUN_MELEE
                || type == ActionType.MELEE_ATTACK
                || type == ActionType.THROWABLE_THROW
                || type == ActionType.BOMB_PLANT
                || type == ActionType.BOMB_DEFUSE;
    }
}
