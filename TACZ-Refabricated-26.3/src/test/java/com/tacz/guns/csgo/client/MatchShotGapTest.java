package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchShotGapTest {
    @Test
    void everyGunKeepsItsOwnTime() {
        MatchShotGap.note("awp", 1_000L, 2_455L);
        MatchShotGap.note("pistol", 1_300L, 1_450L);
        assertEquals(1_055L, MatchShotGap.left("awp", 1_400L));
        assertEquals(50L, MatchShotGap.left("pistol", 1_400L));
        assertEquals(0L, MatchShotGap.left("awp", 2_455L));
        assertEquals(0L, MatchShotGap.left("rifle", 1_400L));
        assertEquals(0L, MatchShotGap.left((String) null, 1_400L));
    }

    @Test
    void anotherServerKnowsNothingOfIt() {
        MatchShotGap.note("awp", 1_000L, 2_455L);
        MatchShotGap.clear();
        assertEquals(0L, MatchShotGap.left("awp", 1_400L));
    }

    @Test
    void manyGunsDoNotPushOutTheOneThatWaits() {
        MatchShotGap.note("waits", 10_000L, 40_000L);
        for (int i = 0; i < 500; i++) MatchShotGap.note("gun" + i, 11_000L + i, 11_000L + i);
        assertEquals(5_000L, MatchShotGap.left("waits", 35_000L));
    }
}
