package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class Cs2InfernoTest {
    /** A flat floor at 0 with a wall at x = 1.5 that has no end, a hole beyond z = 2 and smoke where it is told. */
    private static class Flat implements Cs2Inferno.Place {
        boolean wall;
        boolean hole;
        double smokeFrom = Double.POSITIVE_INFINITY;

        @Override public double floor(double x, double y, double z) { return hole && z > 2 ? Double.NaN : 0.0; }

        @Override public boolean clear(double x1, double y1, double z1, double x2, double y2, double z2) { return !wall || x1 < 1.5 == x2 < 1.5; }

        @Override public boolean smoke(double x, double y, double z) { return x >= smokeFrom; }
    }

    private static Cs2Inferno burn(boolean incendiary, Flat flat, long seed, int ticks) {
        Cs2Inferno fire = new Cs2Inferno(incendiary, 0, 0, 0, flat, new Random(seed));
        for (int i = 0; i < ticks; i++) fire.tick(0.05);
        return fire;
    }

    @Test
    void itSpreadsWithinItsRangeAndKeepsItsDistances() {
        for (long seed = 0; seed < 200; seed++) {
            for (boolean incendiary : new boolean[]{true, false}) {
                Cs2Inferno fire = burn(incendiary, new Flat(), seed, 60);
                assertTrue(fire.flames().size() >= (incendiary ? 6 : 9) && fire.flames().size() <= Cs2Inferno.MAX_FLAMES, incendiary + " " + seed + ": " + fire.flames().size());
                for (Cs2Inferno.Flame a : fire.flames()) {
                    assertTrue(Math.hypot(a.x, a.z) <= (incendiary ? 2.794 : 3.81) + 1e-9);
                    for (Cs2Inferno.Flame b : fire.flames()) assertTrue(a == b || Math.hypot(a.x - b.x, a.z - b.z) >= Cs2Inferno.SPACING - 1e-9);
                }
            }
        }
    }

    @Test
    void theIncendiaryIsThereAtOnceTheMolotovTakesItsTime() {
        double fast = 0;
        double slow = 0;
        for (long seed = 0; seed < 100; seed++) {
            fast += burn(true, new Flat(), seed, 6).flames().size() / (double) burn(true, new Flat(), seed, 60).flames().size();
            slow += burn(false, new Flat(), seed, 6).flames().size() / (double) burn(false, new Flat(), seed, 60).flames().size();
        }
        assertTrue(fast > 85, "after 0.3 s " + fast + " % of the incendiary");
        assertTrue(slow < 60, "after 0.3 s " + slow + " % of the molotov");
    }

    @Test
    void notThroughAWallAndNotOverAHole() {
        Flat flat = new Flat();
        flat.wall = true;
        flat.hole = true;
        for (long seed = 0; seed < 100; seed++) {
            for (Cs2Inferno.Flame flame : burn(false, flat, seed, 60).flames()) assertTrue(flame.x < 1.5 && flame.z <= 2.0);
        }
    }

    @Test
    void smokePutsItOut() {
        Flat flat = new Flat();
        Cs2Inferno fire = burn(false, flat, 3, 60);
        int before = fire.flames().size();
        flat.smokeFrom = 0.5;
        assertEquals(before, fire.smother().size() + fire.flames().size());
        assertTrue(fire.flames().size() < before && !fire.out());
        assertTrue(fire.flames().stream().allMatch(flame -> flame.x < 0.5));
        fire.tick(0.05);
        assertEquals(java.util.List.of(), fire.smother(), "nothing lights up in the smoke");
        flat.smokeFrom = -100;
        fire.smother();
        assertTrue(fire.out());
        assertTrue(new Cs2Inferno(false, 0, 0, 0, flat, new Random()).out(), "thrown into a smoke");
    }

    @Test
    void itBurnsForItsTime() {
        assertFalse(burn(false, new Flat(), 1, 139).out());
        assertTrue(burn(false, new Flat(), 1, 141).out());
        assertFalse(burn(true, new Flat(), 1, 109).out());
        assertTrue(burn(true, new Flat(), 1, 111).out());
    }

    @Test
    void whoStandsInItIsHurt() {
        Cs2Inferno fire = new Cs2Inferno(false, 0, 0, 0, new Flat(), new Random(1));
        assertTrue(fire.burns(0.8, 0, 0, 0.3), "beside the flame");
        assertFalse(fire.burns(0.9, 0, 0, 0.3));
        assertTrue(fire.burns(0, 1.2, 0, 0.3), "a jump is not enough");
        assertFalse(fire.burns(0, 3.0, 0, 0.3), "a floor above");
        assertFalse(fire.burns(0, -2.0, 0, 0.3), "a floor below");
        assertEquals(8.0, Cs2Inferno.DAMAGE, 1e-9);
        Flat door = new Flat();
        door.wall = true;
        fire = new Cs2Inferno(false, 1.4, 0, 0, door, new Random(1));
        assertTrue(fire.burns(1.1, 0, 0, 0.3));
        assertFalse(fire.burns(1.8, 0, 0, 0.3), "behind a closed door");
    }
}
