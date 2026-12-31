package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UseReachTest {
    private static boolean reaches(double dx, double dy, double dz) {
        return UseReach.reaches(dx, dy, dz, 0.6, 1.8);
    }

    @Test
    void twoBlocksFromTheBodyAndALittleForTheNetwork() {
        assertTrue(reaches(0.0, 0.0, 0.0));
        assertTrue(reaches(2.3, 0.0, 0.0)); // 2.03 blocks beside the body
        assertTrue(reaches(0.0, 0.0, -2.8));
        assertFalse(reaches(2.9, 0.0, 0.0));
        assertFalse(reaches(2.2, 0.0, 2.2));
    }

    @Test
    void aboveTheHeadAndBelowTheFeet() {
        assertTrue(reaches(0.0, 3.8, 0.0));
        assertFalse(reaches(0.0, 4.5, 0.0));
        assertTrue(reaches(0.0, -2.4, 0.0));
        assertFalse(reaches(0.0, -2.6, 0.0));
    }
}
