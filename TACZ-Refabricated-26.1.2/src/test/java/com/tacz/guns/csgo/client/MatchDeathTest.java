package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchDeathTest {
    @Test
    void thePageComesOnlyToWhoIsLeftLyingThere() {
        long start = 10_000_000L;
        for (long at = 0L; at < MatchDeath.LONGEST_MS; at += 50L) assertTrue(MatchDeath.noPage(start + at));
        assertFalse(MatchDeath.noPage(start + MatchDeath.LONGEST_MS));
        assertFalse(MatchDeath.noPage(start + MatchDeath.LONGEST_MS + 50L));
        // The next death counts from its own beginning.
        long next = start + MatchDeath.LONGEST_MS + 50L + MatchDeath.PAUSE_MS + 1L;
        assertTrue(MatchDeath.noPage(next));
    }
}
