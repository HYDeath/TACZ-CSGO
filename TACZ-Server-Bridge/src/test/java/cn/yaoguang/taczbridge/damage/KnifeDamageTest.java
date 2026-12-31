package cn.yaoguang.taczbridge.damage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnifeDamageTest {
    @Test
    void arenaNumbersMatchCs2() {
        assertEquals(40.0, KnifeDamage.arena(true, false, true, false));
        assertEquals(25.0, KnifeDamage.arena(true, false, false, false));
        assertEquals(90.0, KnifeDamage.arena(true, true, true, false));
        assertEquals(90.0, KnifeDamage.arena(true, true, false, false));
        assertEquals(65.0, KnifeDamage.arena(false, false, true, false));
        assertEquals(180.0, KnifeDamage.arena(false, true, true, false));
    }

    @Test
    void kevlarLeavesEightyFivePercent() {
        assertEquals(34.0, KnifeDamage.arena(true, false, true, true));
        assertEquals(21.0, KnifeDamage.arena(true, false, false, true));
        assertEquals(76.0, KnifeDamage.arena(true, true, true, true));
        assertEquals(55.0, KnifeDamage.arena(false, false, true, true));
        assertEquals(153.0, KnifeDamage.arena(false, true, true, true));
    }

    @Test
    void lightAndHeavyNeverDealTheSameDamage() {
        for (boolean back : new boolean[]{false, true}) {
            for (boolean armored : new boolean[]{false, true}) {
                assertNotEquals(KnifeDamage.arena(true, back, true, armored),
                        KnifeDamage.arena(false, back, true, armored));
            }
        }
        assertTrue(KnifeDamage.HEAVY_RATIO > 1.5);
    }

    @Test
    void heavyIsSlowerThanLight() {
        assertEquals(500L, KnifeDamage.intervalMillis(true));
        assertEquals(1_000L, KnifeDamage.intervalMillis(false));
        for (String knife : new String[]{"cs2knife:m9", "otherknife:sabre"}) {
            assertTrue(KnifeDamage.knifeGunIntervalMillis(knife, true) < KnifeDamage.knifeGunIntervalMillis(knife, false), knife);
        }
        assertEquals(500L, KnifeDamage.knifeGunIntervalMillis("mcs2:t_knife", true));
        assertEquals(1_000L, KnifeDamage.knifeGunIntervalMillis("cs2knife:karambit", false));
    }

    @Test
    void aGunPackKnifeSwingCannotRestartBeforeItsStrikeLands() {
        for (String knife : new String[]{"cs2knife:ct_knife", "cs2knife:butterfly_knife_lore", "cs2knife:karambit_fade", "otherknife:sabre"}) {
            long strikeMs = KnifeDamage.strikeDelayTicks(knife) * 50L;
            assertTrue(strikeMs < KnifeDamage.knifeGunIntervalMillis(knife, true), knife);
            assertTrue(strikeMs < KnifeDamage.knifeGunIntervalMillis(knife, false), knife);
        }
        // the damage lands where the animation shows the hit, not at the click
        assertEquals(2L, KnifeDamage.strikeDelayTicks("cs2knife:m9"));
        assertEquals(11L, KnifeDamage.strikeDelayTicks("otherknife:sabre"));
    }

    @Test
    void firstSwingNeedsARest() {
        assertTrue(KnifeDamage.firstSwing(10_000L, 0L));
        assertFalse(KnifeDamage.firstSwing(10_000L, 10_000L));
        assertFalse(KnifeDamage.firstSwing(10_400L, 10_000L));
        assertTrue(KnifeDamage.firstSwing(10_401L, 10_000L));
    }

    @Test
    void attackerBehindVictimIsBackstab() {
        assertTrue(KnifeDamage.backstab(0, 0, 1, 0, 0, -1));
        assertFalse(KnifeDamage.backstab(0, 0, 1, 0, 0, 1));
        assertFalse(KnifeDamage.backstab(0, 0, 1, 1, 0, 0));
    }

    @Test
    void gunPackKnivesAreRecognised() {
        assertTrue(KnifeDamage.isKnifeGun("cs2knife:butterfly_knife_lore", "cs2knife:melee_weapon"));
        assertTrue(KnifeDamage.isKnifeGun("cs2knife:m9", "cs2knife:melee_weapon"));
        assertTrue(KnifeDamage.isKnifeGun("mcs2:ct_knife", null));
        assertFalse(KnifeDamage.isKnifeGun("cs2_wt:ak47", "tacz:762x39"));
        assertFalse(KnifeDamage.isKnifeGun(null, null));
    }
}
