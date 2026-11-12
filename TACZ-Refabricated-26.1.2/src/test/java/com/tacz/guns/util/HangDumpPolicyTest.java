package com.tacz.guns.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HangDumpPolicyTest {
    @Test
    void allowsFirstDumpAndThenRateLimits() {
        assertTrue(HangDumpPolicy.shouldDump(0, 1_000, 0));
        assertFalse(HangDumpPolicy.shouldDump(1, 30_000, 1_000));
        assertTrue(HangDumpPolicy.shouldDump(1, 61_000, 1_000));
    }

    @Test
    void stopsAfterFiveDumps() {
        assertFalse(HangDumpPolicy.shouldDump(HangDumpPolicy.MAX_DUMPS, 1_000_000, 0));
    }
}
