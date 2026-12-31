package com.tacz.guns.compat.lrtactical;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrenadePullTest {
    private final GrenadePull pull = new GrenadePull();

    /** Runs the ticks and returns the speed of the last one; none before it may throw. */
    private float ticks(String buttons) {
        float speed = 0.0f;
        for (char c : buttons.toCharArray()) {
            assertEquals(0.0f, speed);
            boolean left = c == 'l' || c == 'b';
            boolean right = c == 'r' || c == 'b';
            if (left || right) pull.press("flash", 3, right);
            speed = pull.tick(left, right);
        }
        return speed;
    }

    /** cl_grenadecrosshairdelay_* 2: the lines come two seconds after the pin is out. */
    @Test
    void countsHowLongThePinIsOut() {
        ticks(".........");
        assertEquals(0, pull.held());
        ticks("l".repeat(40));
        assertEquals(40, pull.held());
        ticks(".");
        assertEquals(0, pull.held());
        ticks("rrr");
        assertEquals(3, pull.held());
    }

    @Test
    void throwsWithTheButtonThatWasDownLast() {
        assertEquals(ThrowForce.LEFT, ticks("lllll."));
        assertEquals(ThrowForce.RIGHT, ticks("rrrrr."));
        assertEquals(ThrowForce.BOTH, ticks("lllbbb."));
        assertEquals(2.25f, ThrowForce.BOTH);
    }

    @Test
    void twoButtonsNeedNotComeUpInTheSameTick() {
        assertEquals(ThrowForce.BOTH, ticks("bbbbl."));
        assertEquals(ThrowForce.BOTH, ticks("bbbbrr."));
        assertEquals(ThrowForce.LEFT, ticks("bbbblllll."));
    }

    @Test
    void aClickShorterThanATickThrowsToo() {
        pull.press("flash", 3, false);
        assertEquals(ThrowForce.LEFT, pull.tick(false, false));
        assertEquals(0.0f, pull.tick(false, false));
        pull.press("flash", 3, true);
        assertEquals(ThrowForce.RIGHT, pull.tick(false, false));
    }

    @Test
    void anotherWeaponPutsThePinBack() {
        ticks("lll");
        assertTrue(pull.holds("flash", 3));
        assertFalse(pull.holds("flash", 4));
        assertFalse(pull.holds("smoke", 3));
        assertEquals(1.0f, ticksHeld(), 0.0001f);
        pull.cancel();
        assertEquals(0.0f, pull.tick(false, false));
    }

    private float ticksHeld() {
        ticks("lll");
        return pull.drawnBack(1.0f);
    }
}
