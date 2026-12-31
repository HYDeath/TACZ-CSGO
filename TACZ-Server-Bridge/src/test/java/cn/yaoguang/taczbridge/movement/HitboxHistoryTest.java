package cn.yaoguang.taczbridge.movement;

import cn.yaoguang.taczbridge.movement.HitboxHistory.Position;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HitboxHistoryTest {
    private static final long TICK = 50_000_000L;

    private static Position at(double x) { return new Position(x, 64.0, 0.0, 1.8); }

    @Test
    void aRunnerIsFoundWhereTheShooterSawThem() {
        HitboxHistory history = new HitboxHistory();
        for (int tick = 0; tick <= 60; tick++) history.add(tick * TICK, at(tick * 0.25));
        assertEquals(15.0 - 0.5, history.at(60 * TICK - HitboxHistory.rewindNanos(0), at(15.0)).x(), 1.0e-6);
        assertEquals(15.0 - 0.9, history.at(60 * TICK - HitboxHistory.rewindNanos(80), at(15.0)).x(), 1.0e-6);
        assertEquals(HitboxHistory.rewindNanos(200), HitboxHistory.rewindNanos(900));
    }

    @Test
    void somebodyWhoStoodStillDoesNotSlideFromTheirOldPlace() {
        HitboxHistory history = new HitboxHistory();
        history.add(0L, at(0.0));
        history.add(100 * TICK, at(0.3));
        assertEquals(0.0, history.at(97 * TICK, at(0.3)).x(), 1.0e-6);
        assertEquals(0.15, history.at(99 * TICK, at(0.3)).x(), 1.0e-6);
        assertEquals(0.3, history.at(400 * TICK, at(0.3)).x(), 1.0e-6);
    }

    @Test
    void teleportsAreNotRewound() {
        HitboxHistory history = new HitboxHistory();
        history.add(0L, at(0.0));
        assertEquals(50.0, history.at(0L, at(50.0)).x(), 1.0e-6);
        history.add(TICK, at(50.0));
        assertEquals(50.0, history.at(0L, at(50.0)).x(), 1.0e-6);
        assertEquals(7.0, new HitboxHistory().at(0L, at(7.0)).x(), 1.0e-6);
    }

    /** The server puts players a few blocks aside without a movement, for instance at the start of a round. */
    @Test
    void whoeverWasPutAsideAndStandsStillIsHitWhereTheyStand() {
        HitboxHistory history = new HitboxHistory();
        history.add(0L, at(0.0));
        assertEquals(3.0, history.at(400 * TICK, at(3.0)).x(), 1.0e-6);
        assertEquals(0.05, history.at(400 * TICK, at(0.05)).x(), 0.06);
    }

    @Test
    void speedComesBackAfterAHit() {
        assertEquals(0.35, HitSlowdown.ofGun(0.0), "no gun stops anybody dead");
        assertEquals(0.4, HitSlowdown.ofGun(0.4));
        assertEquals(1.0, HitSlowdown.ofGun(1.0));
        assertEquals(0.464, HitSlowdown.recover(0.4, 2L), 1.0e-9);
        assertEquals(1.0, HitSlowdown.recover(0.98, 2L), 1.0e-9);
    }
}
