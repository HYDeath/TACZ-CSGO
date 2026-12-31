package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.CsgoMatchHudState.Face;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CsgoWatchKeysTest {
    private static Face face(long id, boolean alive) { return new Face(new UUID(0, id), "p" + id, alive); }

    private static final List<Face> CT = List.of(face(1, true), face(2, true), face(3, false));
    private static final List<Face> T = List.of(face(4, true), face(5, false), face(6, true));

    private static Long pick(int side, int index) {
        UUID id = CsgoWatchKeys.numbered(side, CT, T, index);
        return id == null ? null : id.getLeastSignificantBits();
    }

    @Test
    void theNumbersGoFromLeftToRight() {
        assertNull(pick(2, 0), "the leftmost is dead");
        assertEquals(2, pick(2, 1));
        assertEquals(1, pick(2, 2));
        assertEquals(4, pick(2, 3));
        assertEquals(6, pick(2, 5));
        assertNull(pick(2, 6));
    }

    @Test
    void whoPlaysOnlyChoosesAmongTheirOwn() {
        assertEquals(4, pick(0, 0));
        assertNull(pick(0, 3));
        assertEquals(2, pick(1, 1));
        assertNull(pick(1, 3));
    }
}
