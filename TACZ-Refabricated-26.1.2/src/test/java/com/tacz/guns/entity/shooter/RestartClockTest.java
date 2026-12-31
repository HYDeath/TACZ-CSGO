package com.tacz.guns.entity.shooter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestartClockTest {
    private static ShooterDataHolder data(long start, long shot, long shotBefore) {
        ShooterDataHolder data = new ShooterDataHolder();
        data.baseTimestamp = start;
        data.shootTimestamp = shot;
        data.lastShootTimestamp = shotBefore;
        return data;
    }

    @Test
    void theLastShotsKeepTheirRealTime() {
        // Ten minutes on the old clock, the last shot 700 ms before the new start.
        ShooterDataHolder data = data(1_000, 600_000, 599_900);
        data.restartClock(601_700);
        assertEquals(601_700, data.baseTimestamp);
        assertEquals(601_000, data.baseTimestamp + data.shootTimestamp);
        assertEquals(600_900, data.baseTimestamp + data.lastShootTimestamp);
        assertTrue(data.hasShot());
        // 50 ms on the new clock are 750 ms after the last shot, not ten minutes before it.
        assertEquals(750, 50 - data.shootTimestamp);
    }

    @Test
    void aGunThatWasOnlyDrawnHasNoShot() {
        ShooterDataHolder data = data(1_000, -1, -1);
        data.restartClock(50_000);
        assertEquals(-1, data.shootTimestamp);
        assertEquals(-1, data.lastShootTimestamp);
        assertFalse(data.hasShot());
    }

    @Test
    void aShotJustBeforeTheStartIsStillAShot() {
        ShooterDataHolder data = data(1_000, 4_999, 4_899);
        data.restartClock(6_000);
        assertTrue(data.hasShot());
        assertEquals(-2, data.shootTimestamp);
    }

    @Test
    void aShotWithTheTimeOfNoShotIsAShot() {
        ShooterDataHolder data = data(1_000, 200, 100);
        data.shotAt(-1);
        assertTrue(data.hasShot());
        assertEquals(200, data.lastShootTimestamp);
        data.shootTimestamp = 99;
        data.delayNextShot(-100);
        assertTrue(data.hasShot());
    }

    @Test
    void aGunWithoutAShotStaysWithoutOne() {
        ShooterDataHolder data = data(1_000, -1, -1);
        data.delayNextShot(50);
        assertFalse(data.hasShot());
    }
}
