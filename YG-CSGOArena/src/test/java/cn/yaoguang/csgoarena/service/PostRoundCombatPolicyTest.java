package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import org.junit.jupiter.api.Test;

import static cn.yaoguang.csgoarena.service.CombatActionService.ActionType;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostRoundCombatPolicyTest {

    @Test
    void freezeNeverCountsAsCombatLive() {
        assertFalse(PostRoundCombatPolicy.combatLive(RoomState.LIVE, RoundPhase.FREEZE));
        assertFalse(PostRoundCombatPolicy.combatLive(RoomState.ROUND_END, RoundPhase.FREEZE));
    }

    @Test
    void decidedRoundStillCountsAsCombatLive() {
        assertTrue(PostRoundCombatPolicy.combatLive(RoomState.LIVE, RoundPhase.LIVE));
        assertTrue(PostRoundCombatPolicy.combatLive(RoomState.LIVE, RoundPhase.ENDED));
        assertTrue(PostRoundCombatPolicy.combatLive(RoomState.ROUND_END, RoundPhase.ENDED));
        assertFalse(PostRoundCombatPolicy.combatLive(RoomState.LOBBY, RoundPhase.ENDED));
        assertFalse(PostRoundCombatPolicy.combatLive(RoomState.FINISHED, RoundPhase.ENDED));
    }

    @Test
    void gunsStayOpenAfterWinnerIsCalledButBombDoesNot() {
        assertTrue(PostRoundCombatPolicy.allowAfterRoundDecided(ActionType.GUN_FIRE));
        assertTrue(PostRoundCombatPolicy.allowAfterRoundDecided(ActionType.GUN_RELOAD));
        assertFalse(PostRoundCombatPolicy.allowAfterRoundDecided(ActionType.BOMB_PLANT));
        assertFalse(PostRoundCombatPolicy.allowAfterRoundDecided(ActionType.BOMB_DEFUSE));
    }
}
