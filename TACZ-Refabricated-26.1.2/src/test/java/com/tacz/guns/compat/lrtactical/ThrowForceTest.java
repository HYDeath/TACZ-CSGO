package com.tacz.guns.compat.lrtactical;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ThrowForceTest {
    @Test
    void leftIsThreePointFiveAndRightIsOne() {
        assertEquals(3.5f, ThrowForce.speed(false), 0.0001f);
        assertEquals(1.0f, ThrowForce.speed(true), 0.0001f);
        assertEquals(2.25f, ThrowForce.speed(true, true), 0.0001f);
    }
}
