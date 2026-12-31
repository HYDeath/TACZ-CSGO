package cn.yaoguang.taczbridge.cs2data;

import cn.yaoguang.taczbridge.damage.GunDamageResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2DamagePipelineTest {
    private static final Cs2WeaponDefinition AK = new Cs2WeaponDefinition(
            "ak_47", "rifle", "none",
            36.0, 1, 4.0, 1.0, 1.25, 0.75,
            0.98, 500.0, 1.55, 0.775,
            0.1, 600.0, 215.0, 215.0,
            7.01, null, 5.41, null, 182.07, null);

    @Test
    void akHelmetHeadshotExceeds100AtPointBlank() {
        double range = Cs2DamagePipeline.rangeDamage(AK, 0.0);
        double head = range * Cs2DamagePipeline.hitboxMultiplier(AK, GunDamageResolver.HitZone.HEAD);
        Cs2DamagePipeline.ArmorResult armored = Cs2DamagePipeline.applyArmor(
                head, GunDamageResolver.HitZone.HEAD, true, true, AK, 100.0);
        assertEquals(36.0, range, 0.001);
        assertEquals(144.0, head, 0.001);
        assertTrue(armored.healthDamage() >= 100.0, "AK helmet headshot should kill at point blank");
    }

    @Test
    void armorReducesChestButDoesNotZeroIt() {
        double chest = 36.0;
        Cs2DamagePipeline.ArmorResult armored = Cs2DamagePipeline.applyArmor(
                chest, GunDamageResolver.HitZone.CHEST, true, false, AK, 100.0);
        assertEquals(36.0 * 0.775, armored.healthDamage(), 0.001);
        assertTrue(armored.remainingArmor() < 100.0);
        assertTrue(armored.remainingArmor() > 0.0);
    }

    @Test
    void rangeFalloffAppliesEvery500CsUnits() {
        double twelveBlocks = 12.7;
        double expected = 36.0 * Math.pow(0.98, 1.0);
        assertEquals(expected, Cs2DamagePipeline.rangeDamage(AK, twelveBlocks), 0.001);
    }

    @Test
    void legsIgnoreArmor() {
        double legs = 36.0 * 0.75;
        Cs2DamagePipeline.ArmorResult armored = Cs2DamagePipeline.applyArmor(
                legs, GunDamageResolver.HitZone.LIMB, true, true, AK, 100.0);
        assertEquals(legs, armored.healthDamage(), 0.001);
        assertEquals(100.0, armored.remainingArmor(), 0.001);
    }

    @Test
    void headWithoutHelmetIgnoresKevlar() {
        double head = 144.0;
        Cs2DamagePipeline.ArmorResult armored = Cs2DamagePipeline.applyArmor(
                head, GunDamageResolver.HitZone.HEAD, true, false, AK, 100.0);
        assertEquals(144.0, armored.healthDamage(), 0.001);
    }

    @Test
    void falloffTableAkUmpGlock() {
        Cs2WeaponDefinition ump = new Cs2WeaponDefinition(
                "ump_45", "smg", "none",
                35.0, 1, 4.0, 1.0, 1.25, 0.75,
                0.75, 500.0, 1.3, 0.65,
                0.09, 666.0, 230.0, 230.0,
                null, null, null, null, null, null);
        Cs2WeaponDefinition glock = new Cs2WeaponDefinition(
                "glock_18", "pistol", "none",
                30.0, 1, 4.0, 1.0, 1.25, 0.75,
                0.85, 500.0, 0.94, 0.47,
                0.15, 400.0, 240.0, 240.0,
                null, null, null, null, null, null);
        double[] distances = {0, 12.7, 64, 128, 150, 200, 208};
        for (double d : distances) {
            assertEquals(expectedRange(AK, d), Cs2DamagePipeline.rangeDamage(AK, d), 0.001);
            assertEquals(expectedRange(ump, d), Cs2DamagePipeline.rangeDamage(ump, d), 0.001);
            assertEquals(expectedRange(glock, d), Cs2DamagePipeline.rangeDamage(glock, d), 0.001);
        }
        assertEquals(208.0768, AK.maxRangeBlocks(), 0.001);
    }

    @Test
    void armorAppliesOnCsScaleBeforeSurvivalShrink() {
        Cs2DamagePipeline.ArmorResult right = Cs2DamagePipeline.applyArmor(
                36.0, GunDamageResolver.HitZone.CHEST, true, false, AK, 2.0);
        double scene = Cs2DamagePipeline.toSceneHealth(right.healthDamage(), false);
        Cs2DamagePipeline.ArmorResult wrong = Cs2DamagePipeline.applyArmor(
                Cs2DamagePipeline.toMinecraft20Hp(36.0), GunDamageResolver.HitZone.CHEST, true, false, AK, 2.0);
        assertEquals(32.0, right.healthDamage(), 0.001);
        assertEquals(6.4, scene, 0.001);
        assertTrue(Math.abs(wrong.healthDamage() - scene) > 0.5,
                "armor-after-scale must not match armor-before-scale when kevlar is low");
        assertEquals(27.9, Cs2DamagePipeline.toSceneHealth(
                Cs2DamagePipeline.applyArmor(36.0, GunDamageResolver.HitZone.CHEST, true, false, AK, 100.0)
                        .healthDamage(), true), 0.001);
    }

    @Test
    void pointBlankShotgunsKillOnArenaHundredHp() {
        Cs2WeaponDefinition nova = new Cs2WeaponDefinition(
                "nova", "shotgun", "none",
                26.0, 9, 4.0, 1.0, 1.25, 0.75,
                0.7, 500.0, 1.0, 0.5,
                0.88, 68.0, 220.0, 220.0,
                50.0, null, null, null, 83.75, null);
        Cs2WeaponDefinition mag7 = new Cs2WeaponDefinition(
                "mag_7", "shotgun", "none",
                30.0, 8, 4.0, 1.0, 1.25, 0.75,
                0.45, 500.0, 1.5, 0.75,
                0.85, 71.0, 225.0, 225.0,
                30.0, null, null, null, 62.99, null);
        assertEquals(234.0, pointBlankBody(nova), 0.001);
        assertEquals(240.0, pointBlankBody(mag7), 0.001);
        assertEquals(117.0, armoredBody(nova, 100.0), 0.001);
        assertTrue(armoredBody(nova, 100.0) >= 100.0);
        assertTrue(armoredBody(mag7, 100.0) >= 100.0);
    }

    @Test
    void everyPelletMeetsArmourOnItsOwn() {
        var chest = new cn.yaoguang.taczbridge.ballistics.Cs2BulletTrace.Hit(
                null, 36.0, GunDamageResolver.HitZone.CHEST, 5.0, false);
        var leg = new cn.yaoguang.taczbridge.ballistics.Cs2BulletTrace.Hit(
                null, 27.0, GunDamageResolver.HitZone.LIMB, 5.0, false);
        Cs2DamagePipeline.ArmorResult both = Cs2DamagePipeline.applyBullets(
                java.util.List.of(chest, leg), 1.0, true, false, AK, 100.0);
        assertEquals(27.0 + 27.0, both.healthDamage(), 1.0e-9);
        assertTrue(both.remainingArmor() < 100.0);
        Cs2DamagePipeline.ArmorResult mate = Cs2DamagePipeline.applyBullets(
                java.util.List.of(chest), 0.33, false, false, AK, 0.0);
        assertEquals(11.0, mate.healthDamage(), 1.0e-9);
    }

    private static double pointBlankBody(Cs2WeaponDefinition definition) {
        double pellet = Cs2DamagePipeline.rangeDamage(definition, 0.0)
                * Cs2DamagePipeline.hitboxMultiplier(definition, GunDamageResolver.HitZone.CHEST);
        return pellet * definition.pellets;
    }

    private static double armoredBody(Cs2WeaponDefinition definition, double armor) {
        double pellet = Cs2DamagePipeline.rangeDamage(definition, 0.0)
                * Cs2DamagePipeline.hitboxMultiplier(definition, GunDamageResolver.HitZone.CHEST);
        double health = 0.0;
        double remaining = armor;
        for (int i = 0; i < definition.pellets; i++) {
            Cs2DamagePipeline.ArmorResult result = Cs2DamagePipeline.applyArmor(
                    pellet, GunDamageResolver.HitZone.CHEST, true, false, definition, remaining);
            health += result.healthDamage();
            remaining = result.remainingArmor();
        }
        return health;
    }

    private static double expectedRange(Cs2WeaponDefinition def, double blocks) {
        double cs = blocks / Cs2DamagePipeline.BLOCKS_PER_CS_UNIT;
        return def.baseDamage * Math.pow(def.rangeModifier, cs / def.rangeIntervalCsUnits);
    }
}
