package cn.yaoguang.taczbridge.ballistics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HipFireInaccuracyTest {

    @Test
    void standstillUsesStandConeAndFullSpeedUsesMoveCone() {
        assertEquals(5.0, HipFireInaccuracy.lerp(5, 35, 0.0), 1.0e-6);
        assertEquals(5.0, HipFireInaccuracy.lerp(5, 35, 0.02), 1.0e-6);
        assertEquals(35.0, HipFireInaccuracy.lerp(5, 35, 0.16), 1.0e-6);
        assertEquals(20.0, HipFireInaccuracy.lerp(5, 35, 0.09), 0.5);
    }

    @Test
    void recentSpeedWindowKeepsNaturalSlowdownInaccurate() {
        assertEquals(0.12, HipFireInaccuracy.peak(0.04, 0.12, 0.01), 1.0e-9);
    }
}
