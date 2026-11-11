package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RestoreRetryPolicyTest {

    @Test
    void attemptsAreBounded() {
        assertTrue(RestoreRetryPolicy.attemptAllowed(1));
        assertTrue(RestoreRetryPolicy.attemptAllowed(RestoreRetryPolicy.MAX_ATTEMPTS));
        assertFalse(RestoreRetryPolicy.attemptAllowed(RestoreRetryPolicy.MAX_ATTEMPTS + 1));
        assertFalse(RestoreRetryPolicy.attemptAllowed(0));
        assertFalse(RestoreRetryPolicy.attemptAllowed(-1));
    }

    @Test
    void backoffGrowsExponentiallyFromOneSecond() {
        assertEquals(20L, RestoreRetryPolicy.delayTicksAfter(1));
        assertEquals(40L, RestoreRetryPolicy.delayTicksAfter(2));
        assertEquals(80L, RestoreRetryPolicy.delayTicksAfter(3));
        assertEquals(160L, RestoreRetryPolicy.delayTicksAfter(4));
    }

    @Test
    void backoffIsCappedAndNeverOverflows() {
        long cap = RestoreRetryPolicy.delayTicksAfter(1000);
        assertEquals(20L * 30, cap);
        for (int attempt = 1; attempt <= 64; attempt++) {
            long delay = RestoreRetryPolicy.delayTicksAfter(attempt);
            assertTrue(delay >= 20L && delay <= cap, "attempt " + attempt + " delay " + delay);
        }
    }
}
