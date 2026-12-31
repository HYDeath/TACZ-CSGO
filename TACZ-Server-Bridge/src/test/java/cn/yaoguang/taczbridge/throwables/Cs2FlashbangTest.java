package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2FlashbangTest {
    @Test void faceCloseLocksThenFades() {
        Cs2Flashbang.Result result = Cs2Flashbang.evaluate(2.0, 1.0);
        assertTrue(result.holdSeconds() >= 3.15f && result.holdSeconds() <= 3.5f, "hold " + result.holdSeconds());
        assertEquals(2.0f, result.fadeSeconds(), 0.05f);
        assertEquals(1.0f, result.maxAlpha(), 0.01f);
        assertTrue(result.holdSeconds() > 3.1f, "old client clamp 3.1 dropped this packet");
    }

    @Test void chestPopInFrontIsAFullFaceFlash() {
        Cs2Flashbang.Result result = Cs2Flashbang.evaluate(0.6, 0.0);
        assertTrue(result.holdSeconds() >= 3.15f, "hold " + result.holdSeconds());
        assertEquals(1.0f, result.maxAlpha(), 0.01f);
    }

    @Test void feetPopAfterSteppingForwardIsAFullFaceFlash() {
        double look = FlashProximityPolicy.lookDot(
                0.0, 1.62, 1.3,
                0.0, 0.0, 1.0,
                0.0, 0.35, 0.0);
        double distance = Math.hypot(1.3, 1.62 - 0.35);
        Cs2Flashbang.Result result = Cs2Flashbang.evaluate(distance, look);
        assertTrue(result.holdSeconds() >= 3.15f, "hold " + result.holdSeconds());
        assertEquals(1.0f, result.maxAlpha(), 0.01f);
        assertTrue(result.deafenSeconds() >= 5.0f, "deafen " + result.deafenSeconds());
    }

    @Test void headPopBehindTheSkullIsAFullFaceFlash() {
        double look = FlashProximityPolicy.lookDot(
                0.0, 1.62, 0.0,
                0.0, 0.0, 1.0,
                0.0, 1.90, -0.35);
        double dx = 0.0;
        double dy = 1.90 - 1.62;
        double dz = -0.35;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        Cs2Flashbang.Result result = Cs2Flashbang.evaluate(distance, look);
        assertTrue(result.holdSeconds() >= 3.15f, "hold " + result.holdSeconds());
        assertEquals(1.0f, result.maxAlpha(), 0.01f);
    }

    @Test void faceMidHasShorterHold() {
        Cs2Flashbang.Result result = Cs2Flashbang.evaluate(12.0, 1.0);
        assertTrue(result.holdSeconds() >= 1.7f && result.holdSeconds() <= 2.2f, "hold " + result.holdSeconds());
        assertTrue(result.fadeSeconds() >= 1.8f, "fade " + result.fadeSeconds());
        assertEquals(1.0f, result.maxAlpha(), 0.01f);
    }

    @Test void peripheralHasHoldAndHighAlpha() {
        Cs2Flashbang.Result result = Cs2Flashbang.evaluate(8.0, 0.5);
        assertTrue(result.holdSeconds() > 0.4f, "hold " + result.holdSeconds());
        assertTrue(result.fadeSeconds() > 1.0f, "fade " + result.fadeSeconds());
        assertTrue(result.maxAlpha() >= 0.85f, "alpha " + result.maxAlpha());
        assertTrue(result.totalSeconds() < Cs2Flashbang.evaluate(8.0, 1.0).totalSeconds());
    }

    @Test void backCloseIsFogWithNoHold() {
        Cs2Flashbang.Result result = Cs2Flashbang.evaluate(2.0, -1.0);
        assertEquals(0.0f, result.holdSeconds(), 1.0e-4f);
        assertTrue(result.fadeSeconds() >= 0.55f && result.fadeSeconds() <= 1.0f, "fade " + result.fadeSeconds());
        assertTrue(result.maxAlpha() >= 0.35f && result.maxAlpha() <= 0.55f, "alpha " + result.maxAlpha());
    }

    @Test void backFarIsAShortHazeAndDeafens() {
        Cs2Flashbang.Result result = Cs2Flashbang.evaluate(8.0, -1.0);
        assertTrue(result.visual());
        assertEquals(0.0f, result.holdSeconds(), 1.0e-4f);
        assertTrue(result.totalSeconds() < Cs2Flashbang.evaluate(8.0, 1.0).totalSeconds() / 4.0f);
        assertTrue(result.deafenSeconds() >= 3.5f, "deafen " + result.deafenSeconds());
        assertTrue(result.active());
        assertEquals(Cs2Flashbang.deafenSeconds(8.0), result.deafenSeconds(), 1.0e-4f);
    }

    @Test void deafenIgnoresFacing() {
        assertEquals(Cs2Flashbang.deafenSeconds(4.0),
                Cs2Flashbang.evaluate(4.0, 1.0).deafenSeconds(), 1.0e-4f);
        assertEquals(Cs2Flashbang.deafenSeconds(4.0),
                Cs2Flashbang.evaluate(4.0, -1.0).deafenSeconds(), 1.0e-4f);
        assertEquals(0.0f, Cs2Flashbang.deafenSeconds(28.5), 1.0e-4f);
    }

    @Test void beyondRadiusIsZero() {
        assertFalse(Cs2Flashbang.evaluate(28.5, 1.0).active());
    }

    @Test void overlayStaysLockedThenFadesLinearly() {
        Cs2Flashbang.Result face = new Cs2Flashbang.Result(3.5f, 2.0f, 1.0f);
        assertEquals(1.0f, Cs2Flashbang.overlayAlpha(0.0, face), 1.0e-4f);
        assertEquals(1.0f, Cs2Flashbang.overlayAlpha(3.49, face), 1.0e-3f);
        assertEquals(0.5f, Cs2Flashbang.overlayAlpha(4.5, face), 0.02f);
        assertEquals(0.0f, Cs2Flashbang.overlayAlpha(5.5, face), 1.0e-4f);
    }

    @Test void backOverlayStartsAtFogAlpha() {
        Cs2Flashbang.Result back = Cs2Flashbang.evaluate(2.0, -1.0);
        assertEquals(back.maxAlpha(), Cs2Flashbang.overlayAlpha(0.0, back), 1.0e-4f);
        assertTrue(Cs2Flashbang.overlayAlpha(back.fadeSeconds() * 0.5, back) < back.maxAlpha());
        assertEquals(0.0f, Cs2Flashbang.overlayAlpha(back.fadeSeconds(), back), 0.02f);
    }
}
