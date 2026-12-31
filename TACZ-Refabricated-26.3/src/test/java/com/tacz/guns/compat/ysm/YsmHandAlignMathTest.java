package com.tacz.guns.compat.ysm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class YsmHandAlignMathTest {
    private static final float EPS = 1.0e-5f;

    @Test
    void invertThenOpenYsmLeavesOriginAtOrigin() {
        assertNearOrigin(YsmHandAlignMath.transformGunHandPoint(0, 0, 0, true, false, 0, 0, 0));
        assertNearOrigin(YsmHandAlignMath.transformGunHandPoint(0, 0, 0, false, false, 0, 0, 0));
    }

    @Test
    void invertAloneLeavesShoulderInCharacterSpace() {
        float[] left = YsmHandAlignMath.transformGunHandPoint(
                1.45f / 16.0f, 26.125f / 16.0f, 0.1f / 16.0f,
                true, false, 1.45f, 26.125f, 0.1f);
        assertEquals(1.45f / 16.0f, left[0], EPS);
        assertEquals(26.125f / 16.0f, left[1], EPS);
        assertEquals(0.1f / 16.0f, left[2], EPS);
    }

    @Test
    void controllersShoulderSnapsToGunLocator() {
        assertNearOrigin(aligned(true, 1.45f, 26.125f, 0.1f));
        assertNearOrigin(aligned(false, -1.45f, 26.125f, 0.1f));
    }

    @Test
    void defaultBoyShoulderSnapsToGunLocator() {
        assertNearOrigin(aligned(true, 1.45f, 28.2f, 0.0f));
        assertNearOrigin(aligned(false, -1.55f, 27.0f, 0.0f));
    }

    @Test
    void shoulderAlignIsNegativeGeoPivot() {
        assertArrayEquals(
                new float[]{-1.45f / 16.0f, -26.125f / 16.0f, -0.1f / 16.0f},
                YsmHandAlignMath.shoulderAlignBlocks(1.45f, 26.125f, 0.1f),
                EPS);
    }

    @Test
    void taczSteveRotationWithoutCancelFlipsBedrockHandAwayFromGrip() {
        float[] hand = YsmHandAlignMath.transformGunHandPoint(
                2.825f / 16.0f, 18.275f / 16.0f, 0.05f / 16.0f,
                true, true, false, true,
                2.55f, 31.1f, 0.0f);
        assertEquals((2.55f - 2.825f) / 16.0f, hand[0], EPS);
        assertEquals((31.1f - 18.275f) / 16.0f, hand[1], EPS);
        assertEquals(0.05f / 16.0f, hand[2], EPS);
    }

    @Test
    void cancelKeepsWineFoxHandTowardGrip() {
        float[] hand = wineFoxLeftHand(true, true);
        assertEquals((2.825f - 2.55f) / 16.0f, hand[0], EPS);
        assertEquals((18.275f - 31.1f) / 16.0f, hand[1], EPS);
        assertEquals(0.05f / 16.0f, hand[2], EPS);
    }

    @Test
    void cancelKeepsControllersHandTowardGrip() {
        float[] hand = YsmHandAlignMath.transformGunHandPoint(
                1.675f / 16.0f, 16.65f / 16.0f, 0.125f / 16.0f,
                true, true, true, true, false, 1.45f, 26.125f, 0.1f);
        assertEquals((1.675f - 1.45f) / 16.0f, hand[0], EPS);
        assertEquals((16.65f - 26.125f) / 16.0f, hand[1], EPS);
        assertEquals((0.125f - 0.1f) / 16.0f, hand[2], EPS);
    }

    /** Fingertips of the vanilla arm are 10 pixels below its shoulder; a longer YSM arm must end there too. */
    @Test
    void handsEndWhereTheVanillaHandEnds() {
        float[][] arms = {{1.15f, 16.825f}, {1.75f, 17.025f}, {1.25f, 16.475f}, {1.6f, 18.63253f}}; // default, jk, wedding, mini
        for (float[] arm : arms) {
            float[] hand = YsmHandAlignMath.transformGunHandPoint(arm[0] / 16.0f, arm[1] / 16.0f, 0.0f,
                    true, true, true, true, false, arm[0], YsmHandAlignMath.shoulderForHandEnd(arm[1]), 0.0f);
            assertArrayEquals(new float[]{0.0f, -10.0f / 16.0f, 0.0f}, hand, EPS);
        }
    }

    @Test
    void stevePartIsRotatedModelPartPos() {
        assertArrayEquals(
                new float[]{-5.0f / 16.0f, -2.0f / 16.0f, 0.0f},
                YsmHandAlignMath.steveArmInGunSpace(true),
                EPS);
        assertArrayEquals(
                new float[]{5.0f / 16.0f, -2.0f / 16.0f, 0.0f},
                YsmHandAlignMath.steveArmInGunSpace(false),
                EPS);
    }

    @Test
    void stevePartMovesWineFoxShoulderToVanillaAttach() {
        float[] shoulder = YsmHandAlignMath.transformGunHandPoint(
                2.55f / 16.0f, 31.1f / 16.0f, 0.0f,
                true, true, 2.55f, 31.1f, 0.0f);
        assertEquals(-5.0f / 16.0f, shoulder[0], EPS);
        assertEquals(-2.0f / 16.0f, shoulder[1], EPS);
        assertEquals(0.0f, shoulder[2], EPS);
    }

    @Test
    void stevePartNudgeWineFoxHandTowardAuthoredFist() {
        float[] hand = YsmHandAlignMath.transformGunHandPoint(
                2.825f / 16.0f, 18.275f / 16.0f, 0.05f / 16.0f,
                true, true, 2.55f, 31.1f, 0.0f);
        assertEquals((2.825f - 2.55f) / 16.0f - 5.0f / 16.0f, hand[0], EPS);
        assertEquals((18.275f - 31.1f) / 16.0f - 2.0f / 16.0f, hand[1], EPS);
        assertEquals(0.05f / 16.0f, hand[2], EPS);
    }

    private static float[] wineFoxLeftHand(boolean cancel, boolean tacz) {
        return YsmHandAlignMath.transformGunHandPoint(
                2.825f / 16.0f, 18.275f / 16.0f, 0.05f / 16.0f,
                true, true, cancel, tacz,
                2.55f, 31.1f, 0.0f);
    }

    private static float[] aligned(boolean left, float px, float py, float pz) {
        return YsmHandAlignMath.transformGunHandPoint(
                px / 16.0f, py / 16.0f, pz / 16.0f, left, true, true, true, false, px, py, pz);
    }

    private static void assertNearOrigin(float[] point) {
        assertEquals(0.0f, point[0], EPS);
        assertEquals(0.0f, point[1], EPS);
        assertEquals(0.0f, point[2], EPS);
    }
}
