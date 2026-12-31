package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoMatchDetailsTest {
    @AfterEach
    void forget() {
        CsgoMatchDetails.clear();
    }

    private static void apply(int lossMoney) { CsgoMatchDetails.apply(lossMoney, 16000, 20, 115); }

    @Test
    void timeToBuy() {
        assertEquals(-1, CsgoMatchDetails.buySecondsLeft("FREEZE", 10));
        apply(0);
        assertEquals(30, CsgoMatchDetails.buySecondsLeft("FREEZE", 10));
        assertEquals(15, CsgoMatchDetails.buySecondsLeft("LIVE", 110));
        assertEquals(0, CsgoMatchDetails.buySecondsLeft("LIVE", 40));
        assertEquals(0, CsgoMatchDetails.buySecondsLeft("ENDED", 5));
        assertEquals(4, CsgoMatchDetails.buySecondsLeft("WARMUP", 4));
    }

    @Test
    void moneyOfTheNextRound() {
        apply(0);
        assertEquals(0, CsgoMatchDetails.atLeastNextRound(5000));
        apply(1900);
        assertEquals(2700, CsgoMatchDetails.atLeastNextRound(800));
        assertEquals(16000, CsgoMatchDetails.atLeastNextRound(15000));
    }

    @Test
    void rewardsAreUnknownUntilToldAndAfterTheMatch() {
        assertEquals(-1, CsgoMatchDetails.killReward("cs2_wt:awp"));
        CsgoMatchDetails.applyRewards(Map.of("cs2_wt:awp", 100));
        assertEquals(100, CsgoMatchDetails.killReward("cs2_wt:awp"));
        CsgoMatchDetails.clear();
        assertEquals(-1, CsgoMatchDetails.killReward("cs2_wt:awp"));
    }
}
