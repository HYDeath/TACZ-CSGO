package cn.yaoguang.taczbridge.ballistics;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchFireRateTest {
    private static int shots(long everyMs, long cycleMs, long earlyMs, int seconds) {
        BallisticSessionStore store = new BallisticSessionStore();
        UUID player = UUID.randomUUID();
        int accepted = 0;
        for (long at = 1_000L; at < 1_000L + seconds * 1_000L; at += everyMs) {
            if (store.accept(player, "gun", "cs2_wt:ak47", at * 1_000_000L, cycleMs, at * 1_000_000L, earlyMs) != null) {
                accepted++;
            }
        }
        return accepted;
    }

    @Test
    void aFastClientStillFiresAtTheWeaponsRate() {
        assertEquals(100, shots(100, 100, 50, 10));
        int cheat = shots(50, 100, 50, 10);
        assertTrue(cheat <= 102, "accepted " + cheat);
        int usp = shots(126, 170, 50, 10);
        assertTrue(usp > 45 && usp <= 60, "accepted " + usp);
    }

    private static final BallisticSessionStore.Burst GLOCK = new BallisticSessionStore.Burst(3, 50, 500);

    /** @return how many of the shots at these times (ms) a Glock in burst mode fires */
    private static int burst(java.util.stream.LongStream times) {
        BallisticSessionStore store = new BallisticSessionStore();
        UUID player = UUID.randomUUID();
        return (int) times.filter(at -> store.accept(player, "gun", "cs2_wt:glock_18", at * 1_000_000L, 150,
                at * 1_000_000L, 25, GLOCK) != null).count();
    }

    @Test
    void aBurstIsThreeQuickRoundsAndThenAPause() {
        assertEquals(3, burst(java.util.stream.LongStream.of(1_000, 1_050, 1_100)));
        assertEquals(3, burst(java.util.stream.LongStream.of(1_000, 1_050, 1_100, 1_150, 1_300, 1_450)));
        assertEquals(60, burst(java.util.stream.LongStream.range(0, 20).flatMap(n ->
                java.util.stream.LongStream.of(1_000 + n * 500, 1_052 + n * 500, 1_098 + n * 500))));
    }

    @Test
    void burstModeIsNoWayToFireFaster() {
        int spam = burst(java.util.stream.LongStream.range(0, 1_000).map(n -> 1_000 + n * 10));
        assertTrue(spam <= 63, "accepted " + spam + " in 10 s");
        int brokenOff = burst(java.util.stream.LongStream.range(0, 100).map(n -> 1_000 + n * 100));
        assertTrue(brokenOff <= 10_000 / 150 + 1, "accepted " + brokenOff + " in 10 s");
        for (int rounds = 1; rounds <= 2; rounds++) {
            for (int pause = 100; pause <= 400; pause += 25) {
                int fired = pairs(rounds, pause, false, false);
                assertTrue(fired <= 10_000 / 150 + 3, rounds + " rounds, pause " + pause + ": " + fired);
                fired = pairs(rounds, pause, true, false);
                assertTrue(fired <= 10_000 / 150 + 3, "with a single shot, " + rounds + " rounds, pause " + pause + ": " + fired);
                fired = pairs(rounds, pause, false, true);
                assertTrue(fired <= 10_000 / 150 + 5, "with a false clock, " + rounds + " rounds, pause " + pause + ": " + fired);
            }
        }
    }

    /** Ten seconds of bursts broken off after some rounds; with a single shot in between, or a clock that claims long pauses. */
    private static int pairs(int rounds, int pause, boolean single, boolean falseClock) {
        BallisticSessionStore store = new BallisticSessionStore();
        UUID player = UUID.randomUUID();
        int accepted = 0;
        long claimed = 1_000;
        for (long at = 1_000; at < 11_000; at += pause) {
            for (int i = 0; i < rounds; i++) {
                if (i > 0) at += 50;
                claimed = falseClock ? claimed + (i > 0 ? 50 : 5_000) : at;
                if (store.accept(player, "gun", "cs2_wt:glock_18", claimed * 1_000_000L, 150, at * 1_000_000L, 25, GLOCK) != null) accepted++;
            }
            if (!single) continue;
            at += pause;
            if (store.accept(player, "gun", "cs2_wt:glock_18", at * 1_000_000L, 150, at * 1_000_000L, 50) != null) accepted++;
        }
        return accepted;
    }
}
