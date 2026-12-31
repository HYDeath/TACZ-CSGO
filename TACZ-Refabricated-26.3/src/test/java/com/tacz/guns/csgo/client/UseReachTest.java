package com.tacz.guns.csgo.client;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UseReachTest {
    private static final AABB BODY = new AABB(-0.3, 0.0, -0.3, 0.3, 1.8, 0.3);

    @Test
    void eightyUnitsFromTheBody() {
        assertTrue(UseReach.reaches(BODY, new Vec3(2.3, 0.0, 0.0)));
        assertFalse(UseReach.reaches(BODY, new Vec3(2.4, 0.0, 0.0)));
        assertTrue(UseReach.reaches(BODY, new Vec3(0.0, -2.0, 0.0)));
        assertFalse(UseReach.reaches(BODY, new Vec3(0.0, 3.9, 0.0)));
    }

    @Test
    void besideTheSight() {
        Vec3 eye = new Vec3(0.0, 1.6, 0.0);
        Vec3 look = new Vec3(0.0, 0.0, 1.0);
        assertEquals(0.0, UseReach.aside(eye, look, new Vec3(0.0, 1.6, 2.0)), 1.0e-9);
        assertEquals(0.5, UseReach.aside(eye, look, new Vec3(0.5, 1.6, 2.0)), 1.0e-9);
        assertEquals(Double.POSITIVE_INFINITY, UseReach.aside(eye, look, new Vec3(0.0, 1.6, -1.0)));
    }
}
