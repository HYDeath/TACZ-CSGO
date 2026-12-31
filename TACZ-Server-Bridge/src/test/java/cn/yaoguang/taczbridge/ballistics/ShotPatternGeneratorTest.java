package cn.yaoguang.taczbridge.ballistics;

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
    void theFirstCs2BulletStaysWithinItsInaccuracy() {
        for (long seed = 0; seed < 500; seed++) {
            BallisticSessionStore.Shot first = new BallisticSessionStore.Shot(0, seed, 0.0, 0.0, false);
            ShotPatternGenerator.Offset hit = ShotPatternGenerator
                    .generateCs2("cs2_wt:ak47", 1, 6.41, 0.6, first, false).pellets()[0];
            assertTrue(Math.hypot(hit.x(), hit.y()) <= 0.00701 + 1.0e-9);
        }
    }

    @Test
    void shotgunPelletsShareTheInaccuracyAndSpreadOnTheirOwn() {
        BallisticSessionStore.Shot first = new BallisticSessionStore.Shot(0, 7L, 0.0, 0.0, false);
        ShotPatternGenerator.Offset[] tight = ShotPatternGenerator
                .generateCs2("cs2_wt:nova", 9, 50.0, 0.0, first, false).pellets();
        assertEquals(9, tight.length);
        for (ShotPatternGenerator.Offset pellet : tight) assertEquals(tight[0], pellet);
        ShotPatternGenerator.Offset[] spread = ShotPatternGenerator
                .generateCs2("cs2_wt:nova", 9, 0.0, 40.0, first, false).pellets();
        assertTrue(java.util.Arrays.stream(spread).distinct().count() == 9);
        for (ShotPatternGenerator.Offset pellet : spread) {
            assertTrue(Math.hypot(pellet.x(), pellet.y()) <= 0.04 + 1.0e-9);
        }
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
