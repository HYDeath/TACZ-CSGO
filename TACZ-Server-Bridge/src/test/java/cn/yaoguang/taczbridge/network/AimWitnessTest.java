package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AimWitnessTest {
    private final AimWitness witness = new AimWitness();

    private static ShotAim at(double yaw, double pitch) { return new ShotAim((float) yaw, (float) pitch); }

    private int ticks(int count) {
        int refuted = 0;
        for (int i = 0; i < count; i++) if (witness.tick() != null) refuted++;
        return refuted;
    }

    @Test
    void aStillPlayerSendsNoLooks() {
        witness.look(at(10, 5));
        witness.tick();
        assertNull(witness.claim(at(10, 5)));
        assertEquals(0, ticks(10));
    }

    @Test
    void aShotOnTheWayBetweenTwoLooks() {
        witness.look(at(0, 0));
        witness.tick();
        assertNull(witness.claim(at(40, -10)));
        witness.look(at(90, -20));
        assertEquals(0, ticks(10));
    }

    @Test
    void aShotThatWasSentAfterANewerLook() {
        witness.look(at(0, 0));
        witness.tick();
        witness.look(at(60, 0));
        witness.tick();
        assertNull(witness.claim(at(30, 0)));
        assertEquals(0, ticks(10));
    }

    @Test
    void anAimNobodyLooksAtIsRefutedAfterFourTicks() {
        witness.look(at(0, 0));
        witness.tick();
        assertNull(witness.claim(at(25, 0)));
        for (int i = 1; i <= 3; i++) {
            witness.look(at(i, 0));
            assertNull(witness.tick());
        }
        witness.look(at(4, 0));
        AimWitness.Refuted refuted = witness.tick();
        assertNotNull(refuted);
        assertEquals(21.0, refuted.off(), 0.1);
        assertEquals(at(4, 0), refuted.look());
        assertEquals(0, ticks(10));
    }

    @Test
    void behindTheBackAlwaysCounts() {
        for (double turn : new double[]{0, 5, 30, 60}) {
            AimWitness fresh = new AimWitness();
            double yaw = 1000;
            fresh.look(at(yaw, 0));
            fresh.tick();
            int refuted = 0;
            for (int shot = 0; shot < 30; shot++) {
                if (fresh.claim(at(yaw + 180 + (turn > 0 ? 90 : 0), 0)) != null) refuted++;
                yaw += turn * (shot % 2 == 0 ? 1 : -1);
                fresh.look(at(yaw, 0));
                if (fresh.tick() != null) refuted++;
            }
            for (int i = 0; i < 4; i++) if (fresh.tick() != null) refuted++;
            assertEquals(30, refuted, "turning by " + turn);
        }
    }

    /** Turns away once and then stands still: the game sends no look any more. */
    @Test
    void aTurnLongAgoIsNoExcuse() {
        witness.look(at(0, 0));
        witness.tick();
        witness.look(at(180, 0));
        witness.tick();
        for (int i = 0; i < 3; i++) witness.tick();
        int refuted = 0;
        for (int shot = 0; shot < 12; shot++) {
            if (witness.claim(at(0, -38)) != null) refuted++;
            refuted += ticks(6);
        }
        assertEquals(12, refuted);
    }

    /** The game caught up with ten ticks in one frame; the shot left before the frame turned the view. */
    @Test
    void aStutterDoesNotRefuteAShot() {
        witness.look(at(0, 0));
        witness.tick();
        assertNull(witness.claim(at(0, 0)));
        witness.look(at(120, 0));
        assertEquals(0, ticks(10));
        assertNull(witness.claim(at(120, 0)));
        assertEquals(0, ticks(10));
    }

    @Test
    void theServerMayCountWholeTurnsOtherwise() {
        witness.look(at(-170, 0));
        witness.tick();
        witness.claim(at(550, 1));
        assertEquals(0, ticks(10));
        witness.claim(at(200, 0));
        witness.look(at(-150, 0));
        assertEquals(0, ticks(10));
    }

    @Test
    void withoutTickPacketsNothingIsJudged() {
        witness.look(at(0, 0));
        for (int i = 0; i < 100; i++) assertNull(witness.claim(at(180, 0)));
    }

    @Test
    void aFloodOfClaimsDoesNotPushAWrongOneOut() {
        witness.look(at(0, 0));
        witness.tick();
        int refuted = 0;
        for (int i = 0; i < 100; i++) if (witness.claim(at(90, 0)) != null) refuted++;
        assertEquals(68, refuted);
    }

    /** A hand on a mouse: aiming with a tremor, spraying, and flicks of up to 180 degrees that curve and overshoot. */
    @Test
    void nobodyWhoPlaysHonestlyIsRefuted() {
        int shots = 0;
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            AimWitness fresh = new AimWitness();
            int fps = new int[]{20, 45, 60, 144, 240}[seed % 5];
            double yaw = random.nextDouble(-2000, 2000);
            double pitch = random.nextDouble(-30, 30);
            double fromYaw = yaw, fromPitch = pitch, toYaw = yaw, toPitch = pitch, bow = 0;
            double start = 0, length = 1;
            double shownYaw = yaw, shownPitch = pitch, sentYaw = Double.NaN, sentPitch = Double.NaN;
            double nextFrame = 0, nextTick = 0, nextShot = 0.2;
            for (int ms = 0; ms < 30_000; ms++) {
                double now = ms / 1000.0;
                if (now >= start + length) {
                    fromYaw = toYaw;
                    fromPitch = toPitch;
                    boolean flick = random.nextInt(3) == 0;
                    toYaw += random.nextGaussian() * (flick ? 80 : 6);
                    toPitch = Math.clamp(toPitch + random.nextGaussian() * (flick ? 15 : 3), -80, 80);
                    bow = random.nextGaussian() * 0.06;
                    start = now;
                    length = flick ? random.nextDouble(0.06, 0.25) : random.nextDouble(0.2, 0.8);
                }
                double t = (now - start) / length;
                double s = t * t * (3 - 2 * t) + 0.04 * Math.sin(Math.PI * t);
                double side = Math.sin(Math.PI * t) * bow;
                yaw = fromYaw + s * (toYaw - fromYaw) - side * (toPitch - fromPitch) + 0.25 * Math.sin(now * 2 * Math.PI * 9);
                pitch = fromPitch + s * (toPitch - fromPitch) + side * (toYaw - fromYaw) + 0.25 * Math.cos(now * 2 * Math.PI * 8);
                if (now >= nextFrame) {
                    nextFrame += 1.0 / fps;
                    shownYaw = yaw;
                    shownPitch = pitch;
                }
                if (now >= nextShot) {
                    nextShot += 0.1;
                    shots++;
                    assertNull(fresh.claim(at(shownYaw, shownPitch)));
                }
                if (now >= nextTick) {
                    nextTick += 0.05;
                    if (shownYaw != sentYaw || shownPitch != sentPitch) {
                        sentYaw = shownYaw;
                        sentPitch = shownPitch;
                        fresh.look(at(shownYaw, shownPitch));
                    }
                    AimWitness.Refuted refuted = fresh.tick();
                    int second = ms / 1000;
                    String who = "seed " + seed + " at " + second + " s";
                    assertNull(refuted, () -> who + ": " + refuted);
                }
            }
        }
        assertTrue(shots > 50_000);
    }
}
