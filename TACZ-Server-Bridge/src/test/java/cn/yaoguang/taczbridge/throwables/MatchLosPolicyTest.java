package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchLosPolicyTest {

    @Test
    void onlyOppositeCombatantsAreHiddenWhenWallsBlock() {
        assertTrue(MatchLosPolicy.applyMatchLos(true, true, false));
        assertFalse(MatchLosPolicy.applyMatchLos(true, true, true));
        assertFalse(MatchLosPolicy.applyMatchLos(true, false, false));
        assertFalse(MatchLosPolicy.applyMatchLos(false, true, false));
        assertTrue(MatchLosPolicy.hideEnemy(true, true));
        assertFalse(MatchLosPolicy.hideEnemy(true, false));
        assertFalse(MatchLosPolicy.hideEnemy(false, true));
    }

    @Test
    void wallHideNeedsStreakAndDistance() {
        assertEquals(1, MatchLosPolicy.nextStreak(0, true));
        assertEquals(0, MatchLosPolicy.nextStreak(4, false));
        assertFalse(MatchLosPolicy.shouldHideWall(6, 4.0, 0L, 10_000L));
        assertFalse(MatchLosPolicy.shouldHideWall(5, 20.0, 0L, 10_000L));
        assertTrue(MatchLosPolicy.shouldHideWall(6, 20.0, 0L, 10_000L));
        assertFalse(MatchLosPolicy.shouldHideWall(12, 20.0, 9_500L, 10_000L));
        assertTrue(MatchLosPolicy.shouldHideWall(6, 20.0, 8_000L, 10_000L));
    }

    @Test
    void smokeHideNeedsTwoConfirms() {
        assertFalse(MatchLosPolicy.shouldHideSmoke(1));
        assertTrue(MatchLosPolicy.shouldHideSmoke(2));
    }

    @Test
    void revealRefreshIsEveryTick() {
        assertEquals(1L, MatchLosPolicy.REVEAL_REFRESH_TICKS);
    }
}
