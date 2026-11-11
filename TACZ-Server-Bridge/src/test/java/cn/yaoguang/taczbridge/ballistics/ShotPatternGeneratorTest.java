package cn.yaoguang.taczbridge.ballistics;

import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShotPatternGeneratorTest {

    @Test
    void smgBurstStaysNearHalfBlockAtTen() {
        double tenth = ShotPatternGenerator.fireConeDegrees(
                ShotPatternGenerator.WeaponClass.SMG, 10, 5.0);
        assertTrue(tenth > 0.7 && tenth < 1.2, "SMG 10th fire cone=" + tenth);
        assertEquals(0.25, ShotPatternGenerator.fireWeight(ShotPatternGenerator.WeaponClass.SMG), 1.0e-9);
        assertEquals(8, ShotPatternGenerator.fireBurstCap(ShotPatternGenerator.WeaponClass.SMG));
    }

    @Test
    void hipFireFloorOpensRifleAndSmg() {
        assertEquals(3.0, ShotPatternGenerator.applyHipFireFloor(0.4,
                ShotPatternGenerator.WeaponClass.RIFLE), 1.0e-9);
        assertEquals(4.0, ShotPatternGenerator.applyHipFireFloor(1.1,
                ShotPatternGenerator.WeaponClass.SMG), 1.0e-9);
        assertEquals(4.0, ShotPatternGenerator.applyHipFireFloor(0.2,
                ShotPatternGenerator.WeaponClass.PISTOL), 1.0e-9);
        assertEquals(0.8, ShotPatternGenerator.applyHipFireFloor(0.8,
                ShotPatternGenerator.WeaponClass.SNIPER), 1.0e-9);
    }

    @Test
    void stillRecoilIsHalfAndFullMoveAddsALittleClimb() {
        assertEquals(0.50, ShotPatternGenerator.stillRecoilMultiplier(0.0), 1.0e-9);
        assertEquals(1.15, ShotPatternGenerator.stillRecoilMultiplier(1.0), 1.0e-9);
        assertEquals(0.825, ShotPatternGenerator.stillRecoilMultiplier(0.5), 1.0e-9);
    }

    @Test
    void arenaHipFireStaysOnCs2EngineScale() {
        Cs2WeaponDefinition ak = new Cs2WeaponDefinition(
                "ak_47", "rifle", "none",
                36, 1, 4, 1, 1.25, 0.75,
                0.98, 500, 1.55, 0.775, 0.1, 600, 215, 215,
                7.01, null, 5.41, null, 182.07, null);
        double stand = Cs2Accuracy.hipFireDegrees(ak, false, false, 0.0);
        double run = Cs2Accuracy.hipFireDegrees(ak, false, false, 0.28);
        assertTrue(stand < 0.05, "stand cone=" + stand);
        assertEquals(Math.toDegrees((7.01 + 182.07) * 0.0001), run, 1.0e-6);
        assertTrue(run < 1.2, "run cone=" + run);
        double cone = ShotPatternGenerator.clampArenaHipFireDegrees(run, ShotPatternGenerator.WeaponClass.RIFLE);
        assertTrue(cone <= 2.0);
        BallisticSessionStore.Shot first = new BallisticSessionStore.Shot(0, 42L, 0.0, 0.0, false);
        ShotPatternGenerator.Result result = ShotPatternGenerator.generate(
                "cs2_wt:ak47", 1, 18.9, first, cone, 0.0, 1.0, true);
        double missAt3 = Math.hypot(result.pellets()[0].x(), result.pellets()[0].y()) * 3.0;
        assertTrue(missAt3 < 0.15, "3-block miss=" + missAt3);
    }

    @Test
    void rifleBurstWeightStaysAtLegacy045() {
        double fifth = ShotPatternGenerator.fireConeDegrees(
                ShotPatternGenerator.WeaponClass.RIFLE, 5, 7.0);
        double legacyFifth = ShotPatternGenerator.resolveConeDegrees(
                7.0 * 5 * ShotPatternGenerator.FIRE_WEIGHT * ShotPatternGenerator.SPREADSHEET_TO_TACZ_RAW,
                ShotPatternGenerator.WeaponClass.RIFLE, 1, null);
        assertEquals(legacyFifth, fifth, 1.0e-9);
        assertEquals(0.45, ShotPatternGenerator.fireWeight(ShotPatternGenerator.WeaponClass.RIFLE), 1.0e-9);
        assertEquals(10, ShotPatternGenerator.fireBurstCap(ShotPatternGenerator.WeaponClass.RIFLE));
    }
}
