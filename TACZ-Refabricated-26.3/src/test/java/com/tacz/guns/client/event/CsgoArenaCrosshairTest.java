package com.tacz.guns.client.event;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoArenaCrosshairTest {
    @Test
    void staysOnePixelThick() {
        assertEquals(1, CsgoArenaCrosshair.THICKNESS);
        assertEquals(4, CsgoArenaCrosshair.ARM);
        assertEquals(2, CsgoArenaCrosshair.gap(0.0, false));
        assertEquals(4, CsgoArenaCrosshair.gap(0.0, true));
    }
}
