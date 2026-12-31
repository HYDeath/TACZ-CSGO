package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.CsgoMates.Mate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoMatesTest {
    @AfterEach
    void clear() { CsgoMates.clear(); }

    private static Mate mate(long id, int health, int most) { return new Mate(new UUID(0, id), health, most, 0, false, false, 800, List.of(), ""); }

    @Test
    void theBarShowsAsLongAsSomebodyLives() {
        assertEquals(50, mate(1, 100, 100).bar(50));
        assertEquals(25, mate(1, 50, 100).bar(50));
        assertEquals(1, mate(1, 1, 500).bar(50));
        assertEquals(0, mate(1, 0, 100).bar(50));
        assertEquals(50, mate(1, 120, 100).bar(50));
    }

    @Test
    void oneAloneHasNobodyToAsk() {
        UUID self = new UUID(0, 1);
        assertFalse(CsgoMates.any(self));
        CsgoMates.apply(List.of(mate(1, 100, 100)));
        assertFalse(CsgoMates.any(self));
        CsgoMates.apply(List.of(mate(1, 100, 100), mate(2, 100, 100)));
        assertTrue(CsgoMates.any(self));
        // Somebody who only watches is told of both sides and is on none.
        assertFalse(CsgoMates.any(new UUID(0, 3)));
        assertNull(CsgoMates.of(new UUID(0, 3)));
    }
}
