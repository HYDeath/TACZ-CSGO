package cn.yaoguang.taczbridge.cs2data;

import cn.yaoguang.taczbridge.damage.GunDamageResolver;
import cn.yaoguang.taczbridge.damage.KnifeDamage;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Outside a match a CS2 weapon deals its CS2 damage scaled from 100 HP to 20 HP. */
class Cs2SurvivalScaleTest {
    private static double hit(Cs2WeaponRegistry registry, String gunId, double blocks, GunDamageResolver.HitZone zone) {
        Cs2WeaponDefinition weapon = registry.resolveGun(gunId);
        assertNotNull(weapon, gunId);
        return Cs2DamagePipeline.toMinecraft20Hp(Cs2DamagePipeline.rangeDamage(weapon, blocks))
                * Cs2DamagePipeline.hitboxMultiplier(weapon, zone);
    }

    @Test
    void everySkinOfOneGunDealsTheSameDamage() throws IOException {
        Cs2WeaponRegistry registry = Cs2WeaponRegistry.loadFromClasspath();
        double plain = hit(registry, "cs2_wt:ak47", 2.0, GunDamageResolver.HitZone.CHEST);
        assertEquals(plain, hit(registry, "cs2guns:ak47_red", 2.0, GunDamageResolver.HitZone.CHEST), 1.0e-9);
        assertEquals(plain, hit(registry, "mcs2:cs_ak_vulcan", 2.0, GunDamageResolver.HitZone.CHEST), 1.0e-9);
        assertEquals(hit(registry, "cs2_wt:awp", 2.0, GunDamageResolver.HitZone.CHEST),
                hit(registry, "cs2guns:awp_longju", 2.0, GunDamageResolver.HitZone.CHEST), 1.0e-9);
    }

    @Test
    void numbersAreAFifthOfCs2() throws IOException {
        Cs2WeaponRegistry registry = Cs2WeaponRegistry.loadFromClasspath();
        // AK-47: 36 to the chest, x4 to the head, x0.75 to the legs
        assertEquals(7.2, hit(registry, "cs2_wt:ak47", 0.0, GunDamageResolver.HitZone.CHEST), 1.0e-9);
        assertEquals(28.8, hit(registry, "cs2_wt:ak47", 0.0, GunDamageResolver.HitZone.HEAD), 1.0e-9);
        assertEquals(5.4, hit(registry, "cs2_wt:ak47", 0.0, GunDamageResolver.HitZone.LIMB), 1.0e-9);
        // AWP: 115 to the chest is more than a 20 HP player has
        assertTrue(hit(registry, "cs2_wt:awp", 0.0, GunDamageResolver.HitZone.CHEST) > 20.0);
        // USP-S: 35 in CS2, so three body shots on an unarmored player, as there
        assertEquals(7.0, hit(registry, "cs2_wt:usp", 0.0, GunDamageResolver.HitZone.CHEST), 1.0e-9);
        // damage still falls off with distance
        assertTrue(hit(registry, "cs2_wt:glock_18", 30.0, GunDamageResolver.HitZone.CHEST)
                < hit(registry, "cs2_wt:glock_18", 2.0, GunDamageResolver.HitZone.CHEST));
    }

    @Test
    void armorFactorIsTheCs2ArmorPenetration() throws IOException {
        Cs2WeaponRegistry registry = Cs2WeaponRegistry.loadFromClasspath();
        assertEquals(0.775, Cs2DamagePipeline.armorFactor(registry.resolveGun("cs2_wt:ak47")), 1.0e-9);
        assertEquals(0.505, Cs2DamagePipeline.armorFactor(registry.resolveGun("cs2_wt:usp")), 1.0e-9);
    }

    @Test
    void cs2KnivesKeepCs2NumbersOnTheTwentyHealthScale() {
        assertTrue(KnifeDamage.isCs2Knife("cs2knife:karambit_fade"));
        assertTrue(KnifeDamage.isCs2Knife("cs2_wt:karambit"));
        assertTrue(KnifeDamage.isCs2Knife("mcs2:ct_knife"));
        assertFalse(KnifeDamage.isCs2Knife("vvipm:jg"));
        assertFalse(KnifeDamage.isCs2Knife("wemql_knife:polaris"));
        assertEquals(8.0, KnifeDamage.arena(true, false, true, false) * Cs2DamagePipeline.MINECRAFT_HEALTH_SCALE, 1.0e-9);
        assertEquals(13.0, KnifeDamage.arena(false, false, true, false) * Cs2DamagePipeline.MINECRAFT_HEALTH_SCALE, 1.0e-9);
    }
}
