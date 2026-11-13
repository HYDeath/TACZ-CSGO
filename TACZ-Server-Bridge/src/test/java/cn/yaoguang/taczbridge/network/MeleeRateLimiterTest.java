package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeleeRateLimiterTest {
    private final UUID player = UUID.randomUUID();

    @Test
    void heldButtonWithJitterKeepsEverySwing() {
        MeleeRateLimiter limiter = new MeleeRateLimiter();
        long[] arrivals = {1_000, 1_460, 2_050, 2_420, 3_010, 3_495};
        for (long at : arrivals) {
            assertTrue(limiter.tryAcquire(player, at, 500).accepted(), "swing at " + at);
        }
    }

    @Test
    void spamClickingCannotBeatTheInterval() {
        MeleeRateLimiter limiter = new MeleeRateLimiter();
        int accepted = 0;
        for (long at = 0; at < 10_000; at += 50) {
            if (limiter.tryAcquire(player, at, 500).accepted()) accepted++;
        }
        // 10 s at one swing per 500 ms, plus the one swing the jitter allowance lets start early.
        assertTrue(accepted <= 21, "accepted " + accepted);
        assertTrue(accepted >= 20, "accepted " + accepted);
    }

    @Test
    void earlySwingBeyondJitterIsRejected() {
        MeleeRateLimiter limiter = new MeleeRateLimiter();
        assertTrue(limiter.tryAcquire(player, 1_000, 1_000).accepted());
        assertFalse(limiter.tryAcquire(player, 1_500, 500).accepted());
        assertTrue(limiter.tryAcquire(player, 2_000, 500).accepted());
    }

    @Test
    void reportsWhenThePreviousSwingBecameReady() {
        MeleeRateLimiter limiter = new MeleeRateLimiter();
        assertEquals(0L, limiter.tryAcquire(player, 1_000, 500).previousReadyAt());
        assertEquals(1_380L, limiter.tryAcquire(player, 1_500, 500).previousReadyAt());
        limiter.clear(player);
        assertEquals(0L, limiter.tryAcquire(player, 1_600, 500).previousReadyAt());
    }
}
