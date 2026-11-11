package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlashProximityPolicyTest {

    @Test
    void sameColumnAsTheEyesIsAFacePop() {
        assertEquals(1.0, FlashProximityPolicy.lookDot(
                0.0, 1.62, 0.0,
                0.0, 0.0, 1.0,
                0.05, 1.92, 0.04), 1.0e-9);
    }

    @Test
    void flashOnTheChestInFrontIsAFacePop() {
        double look = FlashProximityPolicy.lookDot(
                0.0, 1.62, 0.0,
                0.0, 0.0, 1.0,
                0.0, 1.05, 0.35);
        assertTrue(look >= 0.99, "look " + look);
    }

    @Test
    void flashOnTheBackOfTheSkullIsAFacePop() {
        assertEquals(1.0, FlashProximityPolicy.lookDot(
                0.0, 1.62, 0.0,
                0.0, 0.0, 1.0,
                0.0, 1.40, -0.80), 1.0e-9);
    }

    @Test
    void flashAtTheFeetAfterSteppingForwardIsAFacePop() {
        assertEquals(1.0, FlashProximityPolicy.lookDot(
                0.0, 1.62, 1.3,
                0.0, 0.0, 1.0,
                0.0, 0.35, 0.0), 1.0e-9);
    }

    @Test
    void flashTwoBlocksBehindAtEyeHeightStaysBack() {
        double look = FlashProximityPolicy.lookDot(
                0.0, 1.62, 0.0,
                0.0, 0.0, 1.0,
                0.0, 1.62, -2.2);
        assertTrue(look < 0.0, "look " + look);
    }

    @Test
    void farFlashKeepsTheThreeDimensionalLook() {
        double look = FlashProximityPolicy.lookDot(
                0.0, 1.62, 0.0,
                0.0, 0.0, 1.0,
                0.0, 8.0, 8.0);
        assertTrue(look > 0.65 && look < 0.80, "look " + look);
    }

    @Test
    void bodyContactAppliesWithoutLos() {
        assertTrue(FlashProximityPolicy.shouldApply(0.4, false));
        assertTrue(FlashProximityPolicy.shouldApply(1.5, false));
        assertFalse(FlashProximityPolicy.shouldApply(1.51, false));
        assertTrue(FlashProximityPolicy.shouldApply(8.0, true));
        assertFalse(FlashProximityPolicy.shouldApply(28.5, true));
    }

    @Test
    void personalSpaceAppliesWithoutLosAfterAFootPop() {
        assertTrue(FlashProximityPolicy.shouldApply(
                1.85, false,
                0.0, 1.62, 1.3,
                0.0, 0.35, 0.0));
        assertFalse(FlashProximityPolicy.shouldApply(
                2.2, false,
                0.0, 1.62, 0.0,
                0.0, 1.62, -2.2));
    }
}
