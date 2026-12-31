package com.tacz.guns.entity.shooter;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A changed client starts its clock anew as often as it likes and lies about the time of every shot. */
class RestartClockCheatTest {
    private static final long INTERVAL = 100, TOLERANCE = 5, LATE = 400, EARLY = 300, LENGTH = 5_000;

    /** The two checks of LivingEntityShoot: the gun has cooled down, and the time is not too far from the server's. */
    private static boolean counts(ShooterDataHolder data, long now, long timestamp) {
        if (data.hasShot() && INTERVAL - (timestamp - data.shootTimestamp) - TOLERANCE > 0) return false;
        long alpha = now - data.baseTimestamp - timestamp;
        return alpha >= -EARLY && alpha <= LATE;
    }

    /** @param forgets a restart that throws the last shot away, as an earlier try did */
    private static int shots(Random random, boolean restarts, boolean forgets) {
        ShooterDataHolder data = new ShooterDataHolder();
        data.baseTimestamp = 1_000_000;
        int fired = 0;
        for (long now = 1_010_000; now < 1_010_000 + LENGTH; now++) {
            for (int message = 0; message < 12; message++) {
                if (restarts && random.nextInt(4) == 0) {
                    // It came up to three seconds before the server had time for it.
                    data.restartClock(now - (random.nextBoolean() ? 0 : random.nextInt(3_000)));
                    if (forgets) data.shootTimestamp = data.lastShootTimestamp = -1;
                    continue;
                }
                long time = now - data.baseTimestamp;
                long timestamp = switch (random.nextInt(6)) {
                    case 0 -> -1;
                    case 1 -> time + EARLY;
                    case 2 -> time - LATE;
                    case 3 -> random.nextLong();
                    default -> Math.max(time - LATE, data.shootTimestamp + INTERVAL - TOLERANCE);
                };
                if (!counts(data, now, timestamp)) continue;
                data.shotAt(timestamp);
                fired++;
            }
        }
        return fired;
    }

    /** What the two checks have always let through: one shot each 95 ms, and the time a client may be early or late. */
    private static final long MOST = (LENGTH + LATE + EARLY) / (INTERVAL - TOLERANCE) + 1;

    @Test
    void restartsGiveNoShotMore() {
        for (int seed = 0; seed < 60; seed++) {
            int fired = shots(new Random(seed), true, false);
            // A shot at -1 is written down one millisecond earlier: one shot in a hundred.
            assertTrue(fired <= MOST + 1, "seed " + seed + ": " + fired + " shots, at most " + MOST);
            assertTrue(fired > MOST / 2, "this client hardly shoots at all: " + fired);
        }
    }

    @Test
    void thisTestWouldFindARestartThatForgetsTheShot() {
        assertTrue(shots(new Random(1), true, true) > MOST * 4);
    }

    @Test
    void withoutRestartsItIsTheSame() {
        for (int seed = 0; seed < 20; seed++) assertTrue(shots(new Random(seed), false, false) <= MOST);
    }
}
