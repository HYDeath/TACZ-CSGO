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
    void kevlarCutsItToAboutFiftySeven() {
        double armored = Cs2HeGrenade.damage(0.0, true);
        assertTrue(armored >= 55.0 && armored <= 58.0, "armored: " + armored);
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
