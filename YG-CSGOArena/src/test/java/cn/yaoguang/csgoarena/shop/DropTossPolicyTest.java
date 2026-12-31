package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DropTossPolicyTest {

    @Test
    void playerTossFollowsLookAndArcsUp() {
        double[] toss = DropTossPolicy.playerToss(0.0, 0.0, 1.0);
        assertEquals(0.0, toss[0], 1.0e-9);
        assertEquals(DropTossPolicy.PLAYER_FORWARD, toss[2], 1.0e-9);
        assertTrue(toss[1] > DropTossPolicy.PLAYER_UP - 1.0e-9);
    }

    @Test
    void groundTossIsShorterThanPlayerToss() {
        double[] player = DropTossPolicy.playerToss(1.0, 0.0, 0.0);
        double[] ground = DropTossPolicy.groundToss(1.0, 0.0, 0.0, 0);
        double playerH = Math.hypot(player[0], player[2]);
        double groundH = Math.hypot(ground[0], ground[2]);
        assertTrue(groundH < playerH);
        assertEquals(DropTossPolicy.GROUND_UP, ground[1], 1.0e-9);
    }

    @Test
    void deathIndexSpreadsDrops() {
        double[] a = DropTossPolicy.groundToss(0.0, 0.0, 1.0, 0);
        double[] b = DropTossPolicy.groundToss(0.0, 0.0, 1.0, 1);
        assertTrue(Math.abs(a[0] - b[0]) > 1.0e-6 || Math.abs(a[2] - b[2]) > 1.0e-6);
    }

    @Test
    void theThrowComesOnTopOfTheMovement() {
        double[] stand = DropTossPolicy.playerToss(0.0, 0.0, 1.0);
        assertArrayEquals(stand, DropTossPolicy.carried(stand, 0.0, 0.0, 0.0), 1.0e-9);
        double[] run = DropTossPolicy.carried(stand, 0.0, 0.42, 0.32);
        assertEquals(stand[1] + 0.42, run[1], 1.0e-9);
        assertEquals(stand[2] + 0.32, run[2], 1.0e-9);
        assertEquals(stand[2] - 0.32, DropTossPolicy.carried(stand, 0.0, 0.0, -0.32)[2], 1.0e-9);
        // A teleport is no throw.
        double[] far = DropTossPolicy.carried(stand, 500.0, Double.NaN, -500.0);
        assertEquals(DropTossPolicy.MOST_CARRIED, far[0], 1.0e-9);
        assertEquals(stand[1], far[1], 1.0e-9);
    }
}
