package com.tacz.guns.csgo.client;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoKillerViewTest {
    @Test
    void itLooksAtThePlace() {
        assertEquals(0.0f, CsgoKillerView.yaw(new Vec3(0, 0, 5)), 1.0e-3f);
        assertEquals(-90.0f, CsgoKillerView.yaw(new Vec3(5, 0, 0)), 1.0e-3f);
        assertEquals(-45.0f, CsgoKillerView.pitch(new Vec3(3, 3, 0)), 1.0e-3f);
    }

    @Test
    void itTurnsTheShortWay() {
        assertEquals(190.0f, CsgoKillerView.turned(170.0f, -150.0f, 0.5f), 1.0e-3f);
        assertEquals(-150.0f + 360.0f, CsgoKillerView.turned(170.0f, -150.0f, 1.0f), 1.0e-3f);
        assertEquals(170.0f, CsgoKillerView.turned(170.0f, -150.0f, 0.0f), 1.0e-3f);
    }
}
