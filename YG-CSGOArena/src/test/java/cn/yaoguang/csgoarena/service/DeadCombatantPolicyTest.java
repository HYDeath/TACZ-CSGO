package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static cn.yaoguang.csgoarena.service.CombatActionService.ActionType;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeadCombatantPolicyTest {

    @Test
    void livingCombatantKeepsEveryAction() {
        for (ActionType type : ActionType.values()) {
            assertFalse(DeadCombatantPolicy.denyAction(true, type));
        }
    }

    @Test
    void deadCombatantCannotFightOrTouchTheBomb() {
        assertTrue(DeadCombatantPolicy.denyAction(false, ActionType.GUN_FIRE));
        assertTrue(DeadCombatantPolicy.denyAction(false, ActionType.GUN_MELEE));
        assertTrue(DeadCombatantPolicy.denyAction(false, ActionType.MELEE_ATTACK));
        assertTrue(DeadCombatantPolicy.denyAction(false, ActionType.THROWABLE_THROW));
        assertTrue(DeadCombatantPolicy.denyAction(false, ActionType.BOMB_PLANT));
        assertTrue(DeadCombatantPolicy.denyAction(false, ActionType.BOMB_DEFUSE));
        assertFalse(DeadCombatantPolicy.denyAction(false, ActionType.GUN_RELOAD));
        assertFalse(DeadCombatantPolicy.denyAction(false, ActionType.GUN_BOLT));
    }
}
