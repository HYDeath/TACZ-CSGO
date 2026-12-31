package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DrawsTest {
    private static final String HE = "lrtactical:m67";
    private static final String GLOCK = "cs2guns:glock_17_gold";
    private static final long MS = 1_000_000L;
    private static final long SECOND = 950 * MS;

    @Test
    void whatComesIntoTheHandNeedsItsTime() {
        Draws draws = new Draws();
        draws.take(GLOCK, HE, SECOND, 0L);
        assertTrue(draws.tooEarly(HE, 300 * MS));
        assertFalse(draws.tooEarly(HE, 951 * MS));
        assertFalse(draws.tooEarly(GLOCK, 300 * MS), "somebody put a gun into the hand without a switch");
    }

    @Test
    void theSwitchToTheNextWeaponIsHeardBeforeTheThrow() {
        Draws draws = new Draws();
        draws.take(GLOCK, HE, SECOND, 0L);
        draws.take(HE, GLOCK, SECOND, 1_200 * MS);
        assertTrue(draws.justHeld(HE, 1_201 * MS));
        assertTrue(draws.tooEarly(GLOCK, 1_201 * MS), "the throw does not make the next weapon ready");
        assertFalse(draws.justHeld(HE, 2_400 * MS));
    }

    @Test
    void aGrenadeThatWasPutAwayTooEarlyIsNotThrown() {
        Draws draws = new Draws();
        draws.take(GLOCK, HE, SECOND, 0L);
        draws.take(HE, GLOCK, SECOND, 300 * MS);
        assertFalse(draws.justHeld(HE, 301 * MS));
        // Taken again and held long enough
        draws.take(GLOCK, HE, SECOND, 400 * MS);
        draws.take(HE, GLOCK, SECOND, 1_390 * MS);
        assertTrue(draws.justHeld(HE, 1_391 * MS));
    }

    @Test
    void whatWasNeverInTheHandIsNotThrown() {
        Draws draws = new Draws();
        draws.take(null, GLOCK, SECOND, 0L);
        assertFalse(draws.justHeld(HE, 2_000 * MS));
    }

    @Test
    void twoSwitchesInOneMoment() {
        Draws draws = new Draws();
        draws.take(GLOCK, HE, SECOND, 0L);
        draws.take(HE, GLOCK, SECOND, 1_000 * MS);
        draws.take(GLOCK, "cs2knife:t_knife", SECOND, 1_050 * MS);
        assertTrue(draws.justHeld(HE, 1_051 * MS));
        assertFalse(draws.justHeld(GLOCK, 1_051 * MS));
    }

    @Test
    void whatWasPutIntoTheHandWithoutASwitchCounts() {
        Draws draws = new Draws();
        draws.take(null, null, 0L, 0L);
        draws.take(HE, GLOCK, SECOND, 500 * MS);
        assertTrue(draws.justHeld(HE, 501 * MS));
    }
}
