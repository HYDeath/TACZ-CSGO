package com.tacz.guns.client.bridge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class C4LightTest {
    @Test
    void itIsOnWithEveryBeep() {
        assertEquals(1.0f, C4Light.at(38_000));
        assertEquals(1.0f, C4Light.at(37_950));
        assertEquals(0.5f, C4Light.at(37_895), 1.0e-6f);
        assertEquals(0.0f, C4Light.at(37_800));
        assertEquals(1.0f, C4Light.at(37_020));
        assertEquals(1.0f, C4Light.at(1_140));
    }

    /** A longer fuse goes on as the recording begins, and the last second is one tone. */
    @Test
    void beforeAndAfterTheList() {
        assertEquals(1.0f, C4Light.at(38_980));
        assertEquals(0.0f, C4Light.at(38_500));
        assertEquals(1.0f, C4Light.at(1_000));
        assertEquals(1.0f, C4Light.at(0));
    }
}
