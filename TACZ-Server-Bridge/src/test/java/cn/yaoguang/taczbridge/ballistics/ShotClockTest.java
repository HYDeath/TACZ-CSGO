package cn.yaoguang.taczbridge.ballistics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShotClockTest {
    private final ShotClock clock = new ShotClock();

    private long shot(long sentMs, long receivedMs) {
        return clock.shot(sentMs, receivedMs * 1_000_000L);
    }

    @Test
    void theClientsTimesCountThroughJitterAndAStall() {
        assertEquals(5_000, shot(5_000, 100));
        assertEquals(5_100, shot(5_100, 240));
        assertEquals(5_200, shot(5_200, 250));
        // Nothing arrives for a second, then everything at once.
        for (int i = 3; i <= 12; i++) assertEquals(5_000 + i * 100, shot(5_000 + i * 100, 1_300));
        assertEquals(6_300, shot(6_300, 1_400));
    }

    @Test
    void pausesThatNeverHappenedDoNotCount() {
        long first = shot(0, 0);
        long last = first;
        for (int i = 1; i <= 100; i++) last = shot(i * 3_000L, i * 100L);
        assertTrue(last - first <= 10_000 + 500, "claimed 300 s in 10 s, counted " + (last - first));
    }

    @Test
    void waitingSavesUpNothing() {
        shot(0, 0);
        long start = shot(1, 60_000);
        long last = start;
        for (int i = 1; i <= 20; i++) last = shot(1 + i * 1_000L, 60_000 + i * 100L);
        assertTrue(last - start <= 2_000 + 1_000, "counted " + (last - start));
    }

    @Test
    void aClockThatIsSetBackGoesOnWithTheServers() {
        long before = shot(100_000, 0);
        assertEquals(before + 100, shot(40_000, 100));
        assertEquals(before + 200, shot(40_100, 200));
    }

    @Test
    void jumpingBackAndForthGainsNothingEither() {
        long first = shot(1_000, 0);
        long last = first;
        for (int i = 1; i <= 30; i++) last = shot(i % 2 == 0 ? 1_000 : 100_000, i * 100L);
        assertTrue(last - first <= 3_000 + 500, "counted " + (last - first) + " ms in 3 s");
    }

    @Test
    void realPausesCountInFull() {
        long before = shot(1_000, 0);
        assertEquals(before + 700, shot(1_700, 700));
        assertEquals(before + 700 + 30_000, shot(31_700, 30_700));
    }
}
