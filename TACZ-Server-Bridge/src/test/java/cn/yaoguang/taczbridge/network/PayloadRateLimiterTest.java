package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PayloadRateLimiterTest {

    @Test
    void burstThenSteadyRate() {
        PayloadRateLimiter limiter = new PayloadRateLimiter(10, 3);
        long t = 1_000L;
        assertTrue(limiter.tryAcquire(t));
        assertTrue(limiter.tryAcquire(t));
        assertTrue(limiter.tryAcquire(t));
        assertFalse(limiter.tryAcquire(t));
        // 100 ms refills one token at 10/s.
        assertTrue(limiter.tryAcquire(t + 100_000_000L));
        assertFalse(limiter.tryAcquire(t + 100_000_000L));
    }

    @Test
    void idleTimeDoesNotExceedBurst() {
        PayloadRateLimiter limiter = new PayloadRateLimiter(10, 2);
        assertTrue(limiter.tryAcquire(0L));
        long later = 60_000_000_000L;
        assertTrue(limiter.tryAcquire(later));
        assertTrue(limiter.tryAcquire(later));
        assertFalse(limiter.tryAcquire(later));
    }

    @Test
    void realisticClientStaysUnderTaczBudget() {
        PayloadRateLimiter limiter = PayloadRateLimiter.forTaczPayloads();
        // 50 shots + 20 aim changes + a few others per second for ten seconds.
        long step = 1_000_000_000L / 80;
        for (int i = 0; i < 800; i++) {
            assertTrue(limiter.tryAcquire(i * step), "packet " + i);
        }
    }
}
