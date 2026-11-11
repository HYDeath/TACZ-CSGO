package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FieldEnterContinuePolicyTest {

    @Test
    void lobbyAbortDoesNotApplyHands() {
        assertFalse(FieldEnterContinuePolicy.applyHands(true, true, RoomState.LOBBY, true));
        assertFalse(FieldEnterContinuePolicy.applyHands(false, true, RoomState.STARTING, true));
        assertFalse(FieldEnterContinuePolicy.applyHands(true, false, RoomState.STARTING, true));
    }

    @Test
    void startingOrLiveKeepsHandsEvenIfMatchIdIsLate() {
        assertTrue(FieldEnterContinuePolicy.applyHands(true, true, RoomState.STARTING, true));
        assertTrue(FieldEnterContinuePolicy.applyHands(true, true, RoomState.STARTING, false));
        assertTrue(FieldEnterContinuePolicy.applyHands(true, true, RoomState.LIVE, false));
        assertTrue(FieldEnterContinuePolicy.applyHands(true, true, RoomState.ROUND_END, true));
    }
}
