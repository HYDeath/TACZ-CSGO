package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2FlashProtocolTest {
    @Test void roundTripsTwoPhaseFlash() {
        Cs2Flashbang.Result original = new Cs2Flashbang.Result(2.4f, 2.0f, 1.0f);
        Cs2Flashbang.Result decoded = Cs2FlashProtocol.decode(Cs2FlashProtocol.encode(original));
        assertEquals(original.holdSeconds(), decoded.holdSeconds(), 1.0e-5f);
        assertEquals(original.fadeSeconds(), decoded.fadeSeconds(), 1.0e-5f);
        assertEquals(original.maxAlpha(), decoded.maxAlpha(), 1.0e-5f);
        assertEquals(original.deafenSeconds(), decoded.deafenSeconds(), 1.0e-5f);
    }

    @Test void deafenOnlyRoundTrips() {
        Cs2Flashbang.Result original = new Cs2Flashbang.Result(0.0f, 0.0f, 0.0f, 4.2f);
        Cs2Flashbang.Result decoded = Cs2FlashProtocol.decode(Cs2FlashProtocol.encode(original));
        assertEquals(4.2f, decoded.deafenSeconds(), 1.0e-5f);
        assertFalse(decoded.visual());
    }

    @Test void closeFaceHoldRoundTripsPastTheOldClientClamp() {
        Cs2Flashbang.Result original = Cs2Flashbang.evaluate(0.5, 1.0);
        assertTrue(original.holdSeconds() > 3.1f);
        Cs2Flashbang.Result decoded = Cs2FlashProtocol.decode(Cs2FlashProtocol.encode(original));
        assertEquals(original.holdSeconds(), decoded.holdSeconds(), 1.0e-5f);
    }

    @Test void rejectsMalformedPayload() {
        assertThrows(IllegalArgumentException.class, () -> Cs2FlashProtocol.decode(new byte[2]));
        assertThrows(IllegalArgumentException.class, () -> Cs2FlashProtocol.encode(Cs2Flashbang.NONE));
    }
}
