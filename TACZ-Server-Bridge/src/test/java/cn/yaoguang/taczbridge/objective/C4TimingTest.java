package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4TimingTest {
    @Test
    void beepIntervalUsesSmoothSquaredAcceleration() {
        assertEquals(1_000L, C4Timing.beepIntervalMillis(0.0));
        assertEquals(775L, C4Timing.beepIntervalMillis(0.5));
        assertEquals(100L, C4Timing.beepIntervalMillis(1.0));

        long previous = Long.MAX_VALUE;
        for (int step = 0; step <= 100; step++) {
            long interval = C4Timing.beepIntervalMillis(step / 100.0);
            assertTrue(interval <= previous);
            assertTrue(interval >= 100L && interval <= 1_000L);
            previous = interval;
        }
    }

    @Test
    void pitchRisesWithFuseProgressAndInputsAreClamped() {
        assertEquals(1.0f, C4Timing.beepPitch(-1.0), 0.0001f);
        assertEquals(1.25f, C4Timing.beepPitch(0.5), 0.0001f);
        assertEquals(2.0f, C4Timing.beepPitch(2.0), 0.0001f);
    }

    @Test
    void beepVolumeCoversAudienceWithoutBecomingExcessive() {
        assertEquals(1.0f, C4Timing.beepVolume(0.0), 0.0001f);
        assertEquals(1.0f, C4Timing.beepVolume(Double.NaN), 0.0001f);
        assertEquals(1.0f, C4Timing.beepVolume(16.0), 0.0001f);
        assertEquals(4.0f, C4Timing.beepVolume(64.0), 0.0001f);
        assertEquals(5.25f, C4Timing.beepVolume(84.0), 0.0001f);
        assertEquals(16.0f, C4Timing.beepVolume(256.0), 0.0001f);
    }

    @Test
    void fuseProgressTracksRemainingTime() {
        assertEquals(0.0, C4Timing.fuseProgress(40_000L, 40_000L), 0.0001);
        assertEquals(0.5, C4Timing.fuseProgress(20_000L, 40_000L), 0.0001);
        assertEquals(1.0, C4Timing.fuseProgress(0L, 40_000L), 0.0001);
    }

    @Test
    void explosionDamageFallsOffLinearlyAcrossSixtyTwoBlocks() {
        assertEquals(500.0, C4Timing.explosionDamage(0.0), 0.0001);
        assertEquals(250.0, C4Timing.explosionDamage(31.0), 0.0001);
        assertEquals(0.0, C4Timing.explosionDamage(62.0), 0.0001);
        assertEquals(0.0, C4Timing.explosionDamage(70.0), 0.0001);
    }

    @Test
    void fuseLocksDefuseAtFortySecondsAndExplodesOneSecondLater() {
        assertTrue(!C4Timing.defuseLocked(39_999L, 40_000L));
        assertTrue(C4Timing.defuseLocked(40_000L, 40_000L));
        assertTrue(!C4Timing.shouldExplode(40_000L, 40_000L));
        assertTrue(!C4Timing.shouldExplode(40_999L, 40_000L));
        assertTrue(C4Timing.shouldExplode(41_000L, 40_000L));
    }

    @Test
    void aKitNeverMakesADefuseLonger() {
        assertEquals(200, C4Timing.defuseTicks(false, 200, 100));
        assertEquals(100, C4Timing.defuseTicks(true, 200, 100));
        assertEquals(60, C4Timing.defuseTicks(false, 60, 100));
        assertEquals(60, C4Timing.defuseTicks(true, 60, 100));
        assertEquals(1, C4Timing.defuseTicks(true, 0, 0));
    }

    @Test
    void plantAndDefuseRunOnRealTimeLikeTheFuse() {
        assertEquals(0.0, C4Timing.actionProgress(0L, 200), 0.0001);
        assertEquals(0.5, C4Timing.actionProgress(5_000_000_000L, 200), 0.0001);
        assertEquals(1.0, C4Timing.actionProgress(10_000_000_000L, 200), 0.0001);
        assertEquals(1.0, C4Timing.actionProgress(99_000_000_000L, 200), 0.0001);
    }
}
