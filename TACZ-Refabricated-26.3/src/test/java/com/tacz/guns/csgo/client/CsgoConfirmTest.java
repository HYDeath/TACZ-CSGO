package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoConfirmTest {
    private final CsgoConfirm confirm = new CsgoConfirm();
    private final List<String> list = List.of("dust2", "mirage");

    @Test
    void theSecondClickCounts() {
        assertFalse(confirm.click("dust2", list, 0));
        assertTrue(confirm.asks("dust2", list, 1_000));
        assertTrue(confirm.click("dust2", list, 1_000));
        assertFalse(confirm.asks("dust2", list, 1_001));
    }

    @Test
    void aDoubleClickDoesNot() {
        confirm.click("dust2", list, 0);
        assertFalse(confirm.click("dust2", list, 200));
        assertFalse(confirm.click("dust2", list, 400));
        assertTrue(confirm.click("dust2", list, 750));
    }

    @Test
    void theQuestionEnds() {
        confirm.click("dust2", list, 0);
        assertFalse(confirm.asks("dust2", list, 4_000));
        assertFalse(confirm.click("dust2", list, 4_000));
        assertFalse(confirm.click("mirage", list, 4_500));
        assertFalse(confirm.asks("dust2", list, 4_600));
        confirm.reset();
        assertFalse(confirm.asks("mirage", list, 4_600));
    }

    @Test
    void anotherListTakesItBack() {
        confirm.click("dust2", list, 0);
        confirm.keep(List.of("dust2", "mirage"));
        assertTrue(confirm.asks("dust2", list, 500));
        confirm.keep(List.of("dust2"));
        assertFalse(confirm.asks("dust2", list, 600));
    }

    @Test
    void seesSavedPoints() {
        assertFalse(CsgoConfirm.hasPoints(""));
        assertFalse(CsgoConfirm.hasPoints("map1 | T×0 CT×0 A✗ B✗ RESET✗ SPEC✗ 边界✗ | 冻结15s 回合115s C440s"));
        assertTrue(CsgoConfirm.hasPoints("map1 | T×2 CT×0 A✗ B✗ RESET✗ SPEC✗ 边界✗"));
        assertTrue(CsgoConfirm.hasPoints("map1 | T×0 CT×0 A✓ B✗ RESET✗ SPEC✗ 边界✗"));
    }
}
