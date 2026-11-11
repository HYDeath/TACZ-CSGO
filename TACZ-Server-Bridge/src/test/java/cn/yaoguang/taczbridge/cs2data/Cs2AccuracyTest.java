package cn.yaoguang.taczbridge.cs2data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2AccuracyTest {
    @Test
    void stillBelowDuckThresholdIsAccurate() {
        Cs2WeaponDefinition ak = new Cs2WeaponDefinition(
                "ak_47", "rifle", "none",
                36, 1, 4, 1, 1.25, 0.75,
                0.98, 500, 1.55, 0.775, 0.1, 600, 215, 215,
                7.01, null, 5.41, null, 182.07, null);
        double maxTick = Cs2Accuracy.maxSpeedBlocksPerTick(215);
        double still = Cs2Accuracy.hipFireRaw(ak, false, false, maxTick * 0.10);
        double moving = Cs2Accuracy.hipFireRaw(ak, false, false, maxTick * 0.96);
        assertTrue(still < moving);
        assertEquals(Cs2Accuracy.toTaczRaw(7.01), still, 0.05);
    }

    @Test
    void cycleTimeUsesFiftyMsToleranceFloor() {
        Cs2WeaponDefinition ak = new Cs2WeaponDefinition(
                "ak_47", "rifle", "none",
                36, 1, 4, 1, 1.25, 0.75,
                0.98, 500, 1.55, 0.775, 0.1, 600, 215, 215,
                7.01, null, 5.41, null, 182.07, null);
        assertEquals(100L, ak.cycleTimeMillis());
        assertEquals(50L, Math.max(1L, ak.cycleTimeMillis() - 50L));
    }

    @Test
    void akMovementBandsMatchCs2Table() {
        Cs2WeaponDefinition ak = new Cs2WeaponDefinition(
                "ak_47", "rifle", "none",
                36, 1, 4, 1, 1.25, 0.75,
                0.98, 500, 1.55, 0.775, 0.1, 600, 215, 215,
                7.01, null, 5.41, null, 182.07, null);
        double maxTick = Cs2Accuracy.maxSpeedBlocksPerTick(215);
        assertEquals(215 * 0.0254 / 20.0, maxTick, 1.0e-9);
        assertEquals(0.27305, maxTick, 0.001);
        assertEquals(1.0, Cs2Accuracy.movementScale(0.28, 215), 1.0e-9);
        assertEquals(Cs2Accuracy.toTaczRaw(7.01),
                Cs2Accuracy.hipFireRaw(ak, false, false, 0.0), 0.0001);
        assertEquals(Cs2Accuracy.toTaczRaw(5.41),
                Cs2Accuracy.hipFireRaw(ak, true, false, maxTick * Cs2Accuracy.DUCK_SPEED_FRACTION), 0.0001);
        double walkSpeed = maxTick * 0.52;
        double walkScale = Cs2Accuracy.movementScale(walkSpeed, 215);
        assertEquals(Cs2Accuracy.toTaczRaw(Cs2Accuracy.combinedSpreadsheet(7.01, 182.07, walkScale)),
                Cs2Accuracy.hipFireRaw(ak, false, false, walkSpeed), 0.0001);
        assertEquals(Cs2Accuracy.toTaczRaw(7.01 + 182.07),
                Cs2Accuracy.hipFireRaw(ak, false, false, 0.28), 0.0001);
        assertEquals(Math.toDegrees(7.01 * 0.0001),
                Cs2Accuracy.hipFireDegrees(ak, false, false, 0.0), 1.0e-6);
        assertEquals(Math.toDegrees((7.01 + 182.07) * 0.0001),
                Cs2Accuracy.hipFireDegrees(ak, false, false, 0.28), 1.0e-6);
        assertTrue(Cs2Accuracy.hipFireDegrees(ak, false, false, 0.28) < 1.2);
    }

    @Test
    void airborneIsAtLeastFullMoveTimesOnePointFive() {
        Cs2WeaponDefinition ak = new Cs2WeaponDefinition(
                "ak_47", "rifle", "none",
                36, 1, 4, 1, 1.25, 0.75,
                0.98, 500, 1.55, 0.775, 0.1, 600, 215, 215,
                7.01, null, 5.41, null, 182.07, null);
        double air = Cs2Accuracy.hipFireRaw(ak, false, false, 0.0, true);
        double expected = Math.max(ak.jump(false), 7.01 + 182.07) * 2.0;
        assertEquals(Cs2Accuracy.toTaczRaw(expected), air, 0.0001);
        assertTrue(air > Cs2Accuracy.hipFireRaw(ak, false, false, 0.28));
    }

    @Test
    void smgDefaultsStandAndFireWhenSchemaMissing() {
        Cs2WeaponDefinition mp9 = new Cs2WeaponDefinition(
                "mp9", "smg", "none",
                26, 1, 4, 1, 1.25, 0.75,
                0.97, 500, 1.0, 0.6, 0.07, 857, 240, 240,
                null, null, null, null, 38.64, null);
        assertEquals(18.0, mp9.stand(false), 0.0001);
        assertEquals(5.0, mp9.fire(false), 0.0001);
        assertTrue(mp9.jump(false) >= 38.64);
    }
}
