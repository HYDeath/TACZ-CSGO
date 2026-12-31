package cn.yaoguang.taczbridge.throwables;

import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2GrenadeFlightTest {
    private static double units(double blocksPerTick) {
        return blocksPerTick * 20.0 / Cs2Accuracy.BLOCKS_PER_CS_UNIT;
    }

    @Test
    void aJumpIsHeardAndRollingIsNot() {
        double unit = Cs2Accuracy.BLOCKS_PER_CS_UNIT / 20.0;
        assertEquals(0.0f, Cs2GrenadeFlight.loudness(Cs2GrenadeFlight.GRAVITY));
        assertEquals(0.0f, Cs2GrenadeFlight.loudness(39.0 * unit));
        assertEquals(0.3f, Cs2GrenadeFlight.loudness(40.1 * unit), 0.01f);
        assertEquals(1.0f, Cs2GrenadeFlight.loudness(675.0 * unit));
    }

    @Test
    void leftClickThrowsAt675AndRightClickAt30Percent() {
        Vector still = new Vector();
        double full = Cs2GrenadeFlight.velocity(0, 0, Cs2GrenadeFlight.strength(3.5), still).length();
        double under = Cs2GrenadeFlight.velocity(0, 0, Cs2GrenadeFlight.strength(1.0), still).length();
        assertEquals(675.0, units(full), 0.01);
        assertEquals(202.5, units(under), 0.01);
        assertEquals(0.5, Cs2GrenadeFlight.strength(2.25), 1.0e-9, "a middle throw, once a client sends one");
        assertEquals(1.0, Cs2GrenadeFlight.strength(99.0));
        assertEquals(0.0, Cs2GrenadeFlight.strength(Double.NaN));
    }

    @Test
    void aLevelThrowRisesTenDegreesAndRunningCarries() {
        Vector level = Cs2GrenadeFlight.velocity(0, 0, 1.0, new Vector());
        assertEquals(10.0, Math.toDegrees(Math.asin(level.getY() / level.length())), 0.001);
        assertTrue(level.getZ() > 0.0, "yaw 0 looks to +z");
        assertEquals(-90.0, Cs2GrenadeFlight.throwPitch(-90.0), 1.0e-9);
        assertEquals(90.0, Cs2GrenadeFlight.throwPitch(90.0), 1.0e-9);
        Vector running = Cs2GrenadeFlight.velocity(0, 0, 1.0, new Vector(0, 0, 0.3));
        assertEquals(0.375, running.getZ() - level.getZ(), 1.0e-9);
    }

    @Test
    void aFortyFiveDegreeThrowFliesAboutTheCs2Distance() {
        // v² / g = 675² / 320 = 1424 units on flat ground
        double pitch = -(45.0 - 10.0) * 90.0 / 80.0;
        Vector velocity = Cs2GrenadeFlight.velocity(0, pitch, 1.0, new Vector());
        double y = 0.0;
        double z = 0.0;
        do {
            y += velocity.getY();
            z += velocity.getZ();
            velocity.setY(velocity.getY() - Cs2GrenadeFlight.GRAVITY);
        } while (y > 0.0);
        assertEquals(1424.0 * Cs2Accuracy.BLOCKS_PER_CS_UNIT, z, 1.0);
    }

    @Test
    void aBounceKeepsFortyFivePercent() {
        Vector out = Cs2GrenadeFlight.bounce(new Vector(1, -1, 0), new Vector(0, 1, 0), Cs2GrenadeFlight.ELASTICITY);
        assertEquals(0.45, out.getX(), 1.0e-9);
        assertEquals(0.45, out.getY(), 1.0e-9);
        Vector away = Cs2GrenadeFlight.bounce(new Vector(1, 1, 0), new Vector(0, 1, 0), Cs2GrenadeFlight.ELASTICITY);
        assertEquals(1.0, away.getY(), 1.0e-9, "already leaving the surface");
    }

    /** The same steps the server takes over a flat floor. */
    private static int ticksUntilRest(double viewPitch, double strength) {
        Vector velocity = Cs2GrenadeFlight.velocity(0.0, viewPitch, strength, new Vector());
        double y = 1.6;
        for (int tick = 1; tick <= 300; tick++) {
            Vector next = velocity.clone().setY(velocity.getY() - Cs2GrenadeFlight.GRAVITY);
            y += velocity.getY();
            if (y <= 0.0) {
                next = Cs2GrenadeFlight.bounce(next, new Vector(0, 1, 0), Cs2GrenadeFlight.ELASTICITY);
                if (Cs2GrenadeFlight.comesToRest(next)) return tick;
                y = Cs2GrenadeFlight.RADIUS;
            }
            velocity = next;
        }
        return Integer.MAX_VALUE;
    }

    @Test
    void everyThrowComesToRestSoThatASmokeOpens() {
        for (double strength : new double[]{0.0, 0.5, 1.0}) {
            for (double pitch = -80.0; pitch <= 90.0; pitch += 5.0) {
                int ticks = ticksUntilRest(pitch, strength);
                assertTrue(ticks <= 180, "pitch " + pitch + " strength " + strength + " rests after " + ticks);
            }
        }
    }
}
