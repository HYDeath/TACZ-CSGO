package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2HeGrenadeTest {
    @Test
    void oneGrenadeNeverKillsAFullHealthPlayer() {
        // A grenade on the floor is about 0.9 blocks from the body centre.
        double atFeet = Cs2HeGrenade.damage(0.9, false);
        assertTrue(atFeet < 100.0 && atFeet > 90.0, "at feet: " + atFeet);
        assertTrue(Cs2HeGrenade.damage(0.0, false) < 100.0);
    }

    @Test
    void kevlarLeavesHalfTheArmorRatioOfTheWeaponFile() {
        assertEquals(1.2 / 2.0, Cs2HeGrenade.ARMOR_FACTOR, 1.0e-9); // m_flArmorRatio 1.2
        assertEquals(59.0, Cs2HeGrenade.damage(0.0, true));
        // On the ground at the feet, about 0.9 blocks from the body centre: the well-known 56-57.
        double atTheFeet = Cs2HeGrenade.damage(0.9, true);
        assertTrue(atTheFeet >= 55.0 && atTheFeet <= 57.0, "at the feet: " + atTheFeet);
    }

    @Test
    void damageFallsOffAndStopsAtTheRadius() {
        double near = Cs2HeGrenade.damage(2.0, false);
        double mid = Cs2HeGrenade.damage(4.0, false);
        double far = Cs2HeGrenade.damage(7.0, false);
        assertTrue(near > mid && mid > far && far > 0.0, near + " > " + mid + " > " + far);
        assertEquals(0.0, Cs2HeGrenade.damage(Cs2HeGrenade.RADIUS_BLOCKS + 0.1, false));
        assertEquals(0.0, Cs2HeGrenade.damage(Double.NaN, false));
    }
}
