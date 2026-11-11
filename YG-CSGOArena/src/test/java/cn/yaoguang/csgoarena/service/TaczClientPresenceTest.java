package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TaczClientPresenceTest {

    @Test
    void handshakeAloneIsPresent() {
        assertEquals(TaczClientPresence.Status.PRESENT,
                TaczClientPresence.evaluate(List.of(), true));
        assertEquals(TaczClientPresence.Status.PRESENT,
                TaczClientPresence.evaluate(null, true));
    }

    @Test
    void taczChannelIsPresentWithoutHandshake() {
        assertEquals(TaczClientPresence.Status.PRESENT,
                TaczClientPresence.evaluate(List.of("minecraft:brand", "tacz:c2s_player_shoot"), false));
    }

    @Test
    void emptyChannelsAreUnknownNotPresent() {
        assertEquals(TaczClientPresence.Status.UNKNOWN,
                TaczClientPresence.evaluate(List.of(), false));
        assertEquals(TaczClientPresence.Status.UNKNOWN,
                TaczClientPresence.evaluate(null, false));
        assertFalse(TaczClientPresence.isAllowed(TaczClientPresence.Status.UNKNOWN));
    }

    @Test
    void vanillaChannelsAreAbsent() {
        assertEquals(TaczClientPresence.Status.ABSENT,
                TaczClientPresence.evaluate(List.of("minecraft:brand", "bungeecord:main"), false));
        assertFalse(TaczClientPresence.isAllowed(TaczClientPresence.Status.ABSENT));
    }

    @Test
    void denyCopyMentionsTacz() {
        assertTrue(TaczClientPresence.denyJoinMessage(TaczClientPresence.Status.ABSENT).contains("TACZ"));
        assertTrue(TaczClientPresence.denyJoinMessage(TaczClientPresence.Status.UNKNOWN).contains("TACZ"));
        assertTrue(TaczClientPresence.denyStartMessage().contains("TACZ"));
    }
}
