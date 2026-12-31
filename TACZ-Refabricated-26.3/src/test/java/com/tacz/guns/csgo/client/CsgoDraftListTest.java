package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The server sends what a draft has as one line of text. */
class CsgoDraftListTest {
    private static final String LIST = "a_b-ct | T×5 CT×0 A✓ B✗ RESET✗ SPEC✓ 边界✗ | 冻结15s 回合115s C4 40s";

    @Test
    void everyPointHasItsOwnState() {
        assertEquals(5, CsgoAdminScreen.saved(LIST, "T"));
        assertEquals(0, CsgoAdminScreen.saved(LIST, "CT"));
        assertEquals(1, CsgoAdminScreen.saved(LIST, "A"));
        assertEquals(0, CsgoAdminScreen.saved(LIST, "B"));
        assertEquals(0, CsgoAdminScreen.saved(LIST, "RESET"));
        assertEquals(1, CsgoAdminScreen.saved(LIST, "SPEC"));
        assertEquals(0, CsgoAdminScreen.saved(LIST, "边界"));
    }

    @Test
    void anUnknownTextSaysNothing() {
        assertEquals(-1, CsgoAdminScreen.saved("", "A"));
        assertEquals(-1, CsgoAdminScreen.saved("T出生 5 | A包点 ✔", "A"));
    }
}
