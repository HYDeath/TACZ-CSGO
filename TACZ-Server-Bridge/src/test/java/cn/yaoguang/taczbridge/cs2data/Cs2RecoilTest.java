package cn.yaoguang.taczbridge.cs2data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2RecoilTest {
    private static final double[] AK = Cs2Recoil.table(223, 0.0, 70.0, 30.0, 0.0, true);
    private static final double[] GLOCK = Cs2Recoil.table(4484, 0.0, 20.0, 18.0, 0.0, false);
    private final Cs2Recoil recoil = new Cs2Recoil();

    private void ak(double seconds) {
        recoil.shot(seconds, Math.round(seconds * 1000.0), "ak", AK, true, 0.1, 0.5);
    }

    /** The first kicks the documentation of cs-spray-patterns lists for the AK-47. */
    @Test
    void theAkTableIsTheDocumentedOne() {
        double[] expected = {27.330322265625, 22.5, -17.830387115478516, 21.6328125, 5.800779342651367, 22.955419540405273,
                1.6354007720947266, 25.15306854248047, -15.53862190246582, 27.818880081176758};
        for (int i = 0; i < expected.length; i++) assertEquals(expected[i], AK[i], 1.0e-5, "value " + i);
    }

    @Test
    void theAkSprayClimbsAndThenSwingsSideways() {
        double[] pitch = new double[30];
        double[] yaw = new double[30];
        for (int i = 0; i < 30; i++) {
            ak(5.0 + i * 0.1);
            pitch[i] = recoil.pitch();
            yaw[i] = recoil.yaw();
        }
        assertEquals(0.0, pitch[0]);
        assertEquals(0.0, yaw[0]);
        // Documented for the second bullet.
        assertEquals(-0.209980, pitch[1], 1.0e-5);
        assertEquals(-0.108520, yaw[1], 1.0e-5);
        // The prototype of the same steps in another language.
        assertEquals(-9.7385, pitch[8], 1.0e-3);
        assertEquals(-4.4578, yaw[14], 1.0e-3);
        assertEquals(2.7722, yaw[19], 1.0e-3);
    }

    /** Published by cs-spray-patterns: the last bullet of the M4A4, and the one furthest to the left of the MP9. */
    @Test
    void otherGunsFollowTheirPublishedPatternsToo() {
        double[] m4a4 = Cs2Recoil.table(38965, 0.0, 70.0, 23.0, 0.0, true);
        for (int i = 0; i < 30; i++) recoil.shot(i * 0.09, i * 90L, "m4a4", m4a4, true, 0.09, 0.4);
        assertEquals(-9.329473, recoil.pitch(), 1.0e-5);
        assertEquals(1.065494, recoil.yaw(), 1.0e-5);
        double[] mp9 = Cs2Recoil.table(50729, 0.0, 70.0, 21.0, 1.0, true);
        for (int i = 0; i < 14; i++) recoil.shot(5.0 + i * 0.07, 5_000L + i * 70L, "mp9", mp9, true, 0.07, 0.4);
        assertEquals(-8.821577, recoil.pitch(), 1.0e-5);
        assertEquals(4.906064, recoil.yaw(), 1.0e-5);
    }

    @Test
    void lookingInBetweenChangesNothing() {
        Cs2Recoil watched = new Cs2Recoil();
        for (int i = 0; i < 12; i++) {
            ak(i * 0.1);
            watched.shot(i * 0.1, i * 100L, "ak", AK, true, 0.1, 0.5);
            assertEquals(recoil.pitch(), watched.pitch(), 1.0e-12);
            assertEquals(recoil.yaw(), watched.yaw(), 1.0e-12);
            // Also a little past the next shot, as a frame drawn just before it is.
            for (double t = 0.003; t < 0.12; t += 0.007) watched.at(i * 0.1 + t);
        }
    }

    /** Frames are drawn a few milliseconds after a shot: the view must not jump back to the middle there. */
    @Test
    void theViewDoesNotJumpWhenAShotLeaves() {
        for (int i = 0; i < 10; i++) ak(i * 0.1);
        double before = recoil.pitch();
        for (double t = 0.0; t < 0.02; t += 0.001) {
            recoil.at(0.9 + t);
            assertEquals(before, recoil.pitch(), 0.9, "after " + t);
        }
    }

    @Test
    void theAimComesBackByItself() {
        for (int i = 0; i < 10; i++) ak(i * 0.1);
        recoil.at(1.0);
        assertTrue(recoil.pitch() < -8.0);
        recoil.at(1.9);
        assertEquals(0.0, recoil.pitch(), 0.05);
        recoil.at(60.0);
        assertEquals(0.0, recoil.pitch());
    }

    @Test
    void aPauseStartsThePatternAgain() {
        for (int i = 0; i < 10; i++) ak(i * 0.1);
        ak(2.0);
        ak(2.1);
        // A little speed of the spray is still left.
        assertEquals(-0.209980, recoil.pitch(), 0.02);
        assertEquals(-0.108520, recoil.yaw(), 0.02);
    }

    @Test
    void anotherGunStartsAtItsOwnBeginning() {
        for (int i = 0; i < 5; i++) ak(i * 0.1);
        recoil.shot(3.0, 3_000L, "other ak", AK, true, 0.1, 0.5);
        recoil.shot(3.1, 3_100L, "other ak", AK, true, 0.1, 0.5);
        assertEquals(-0.108520, recoil.yaw(), 0.02);
    }

    @Test
    void pistolsTakeAnyKickButTheSameOnBothSides() {
        Cs2Recoil client = new Cs2Recoil();
        int different = 0;
        for (int i = 0; i < 20; i++) {
            long sent = 1_000L + i * 200L;
            // The server may count a slightly different time, but it takes the same kick.
            double at = sent / 1000.0;
            recoil.shot(at, sent, "glock", GLOCK, false, 0.15, 0.3);
            client.shot(at, sent, "glock", GLOCK, false, 0.15, 0.3);
            assertEquals(recoil.yaw(), client.yaw());
            if (Cs2Recoil.entryOf(sent) != Cs2Recoil.entryOf(sent + 200L)) different++;
        }
        assertTrue(different > 15);
        assertNotEquals(0.0, recoil.pitch());
    }
}
