package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoLobbyTargetTest {
    @Test
    void goesOnFromAnyValueAndStartsAgain() {
        int[] wins = {2, 13, 30};
        assertEquals(13, CsgoLobbyScreen.nextTarget(wins, 2));
        assertEquals(13, CsgoLobbyScreen.nextTarget(wins, 9));
        assertEquals(30, CsgoLobbyScreen.nextTarget(wins, 13));
        assertEquals(2, CsgoLobbyScreen.nextTarget(wins, 30));
        assertEquals(2, CsgoLobbyScreen.previousTarget(wins, 9));
        assertEquals(30, CsgoLobbyScreen.previousTarget(wins, 2));
    }
}
