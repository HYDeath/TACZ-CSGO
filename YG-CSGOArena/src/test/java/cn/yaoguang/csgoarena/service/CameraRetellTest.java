package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CameraRetellTest {
    @Test
    void theSecondArrivalWithinASecondIsNotForgotten() {
        CameraRetell camera = new CameraRetell();
        assertEquals(0L, camera.ask(0L));
        camera.told(0L);
        assertEquals(900L, camera.ask(100L));
        assertEquals(-1L, camera.ask(150L), "one waits already");
        camera.told(1_000L);
        assertEquals(0L, camera.ask(2_500L));
    }

    @Test
    void itDoesNotGoOnForEver() {
        CameraRetell camera = new CameraRetell();
        long now = 0L;
        for (int k = 0; k < CameraRetell.IN_A_ROW; k++, now += 1_000L) camera.told(now);
        assertEquals(-1L, camera.ask(now - 900L));
        assertEquals(0L, camera.ask(now + 5_000L));
        camera.told(now + 5_000L);
        assertEquals(500L, camera.ask(now + 5_500L));
        camera.dropped();
        assertEquals(400L, camera.ask(now + 5_600L));
    }
}
