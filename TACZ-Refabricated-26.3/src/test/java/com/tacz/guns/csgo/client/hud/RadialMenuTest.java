package com.tacz.guns.csgo.client.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RadialMenuTest {
    private static final long MILLI = 1_000_000L;
    private final RadialMenu menu = new RadialMenu();

    @Test
    void theFieldsGoRoundFromTheTop() {
        double[][] ways = {{0, -200}, {150, -150}, {200, 0}, {150, 150}, {0, 200}, {-150, 150}, {-200, 0}, {-150, -150}};
        for (int i = 0; i < ways.length; i++) {
            menu.open(0L);
            menu.move(ways[i][0], ways[i][1], 0L);
            assertEquals(i, menu.chosen());
            assertEquals(i, menu.release(900 * MILLI));
            assertFalse(menu.isOpen());
        }
    }

    @Test
    void aShortPressIsATapAndALongOneIsNothing() {
        menu.open(0L);
        assertFalse(menu.shows(50 * MILLI));
        assertEquals(RadialMenu.TAPPED, menu.release(200 * MILLI));
        menu.open(0L);
        assertTrue(menu.shows(100 * MILLI));
        assertEquals(RadialMenu.NONE, menu.release(201 * MILLI));
        menu.open(0L);
        menu.move(100, 0, 10 * MILLI);
        assertEquals(RadialMenu.NONE, menu.release(500 * MILLI), "not far enough");
    }

    @Test
    void aFieldThatWasJustLeftStillCounts() {
        menu.open(0L);
        menu.move(150, 0, 300 * MILLI);
        menu.move(-150, 0, 400 * MILLI);
        assertEquals(2, menu.release(450 * MILLI));
        menu.open(0L);
        menu.move(150, 0, 100 * MILLI);
        menu.move(-150, 0, 110 * MILLI);
        assertEquals(RadialMenu.NONE, menu.release(251 * MILLI), "and it is no tap");
    }

    /** Whoever moves the mouse far beyond the rim gets to the other side at once. */
    @Test
    void theMouseStaysInTheMenu() {
        menu.open(0L);
        menu.move(5_000, 0, 0L);
        menu.move(-450, 0, 0L);
        assertEquals(6, menu.chosen());
    }
}
