package com.tacz.guns.client.gameplay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RoundsInFlightTest {
    /**
     * Holds the trigger with 100 ms between the shots; the server's magazine is seen {@code ping} ms late.
     *
     * @param staleEvery every so many ticks the number of {@code ping} ms before comes once more
     */
    private static int spray(int rounds, long ping, int refusedShot, int staleEvery, long until) {
        RoundsInFlight flight = new RoundsInFlight();
        long[] sent = new long[200];
        int fired = 0;
        for (long now = 0; now < until; now += 50) {
            long seen = now - (staleEvery > 0 && now / 50 % staleEvery == 0 ? 2 * ping + 200 : ping);
            int taken = 0;
            for (int i = 0; i < fired; i++) if (i != refusedShot && sent[i] <= seen) taken++;
            int magazine = rounds - taken;
            int left = flight.left("m4", 0, magazine, now);
            if (now % 100 != 0 || left < 1) continue;
            flight.fired("m4", 0, magazine, now);
            sent[fired++] = now;
        }
        return fired;
    }

    @Test
    void aMagazineOfTwentyFiresTwentyTimesAtAnyPing() {
        for (long ping : new long[]{0, 50, 100, 150, 300, 600}) assertEquals(20, spray(20, ping, -1, 0, 6_000), "ping " + ping);
    }

    @Test
    void anOlderNumberOfTheServerGivesNoRoundBack() {
        for (int every = 2; every < 9; every++) assertEquals(20, spray(20, 50, -1, every, 6_000), "every " + every);
    }

    @Test
    void theRoundOfARefusedShotCanBeFiredAfterAMoment() {
        assertEquals(20, spray(20, 100, 5, 0, 3_000));
        assertEquals(21, spray(20, 100, 5, 0, 6_000));
        assertEquals(21, spray(20, 100, 19, 0, 6_000));
    }

    @Test
    void anotherGunStartsWithItsOwnMagazine() {
        RoundsInFlight flight = new RoundsInFlight();
        for (int i = 0; i < 5; i++) flight.fired("m4", 0, 20, 5_000 + i);
        assertEquals(15, flight.left("m4", 0, 20, 5_010));
        assertEquals(12, flight.left("usp", 1, 12, 5_020));
        assertEquals(20, flight.left("m4", 0, 20, 5_030));
    }

    @Test
    void theServerCanTakeMoreAndAReloadFillsTheMagazine() {
        RoundsInFlight flight = new RoundsInFlight();
        for (int i = 0; i < 4; i++) flight.fired("m4", 0, 20, 5_000 + 100 * i);
        assertEquals(16, flight.left("m4", 0, 17, 5_400));
        assertEquals(3, flight.left("m4", 0, 3, 5_450));
        assertEquals(20, flight.left("m4", 0, 20, 8_600));
    }
}
