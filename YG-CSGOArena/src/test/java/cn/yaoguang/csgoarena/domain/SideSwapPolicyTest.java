package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SideSwapPolicyTest {

    @Test
    void firstToThirteenSwapsAtStartOfRoundThirteen() {
        assertEquals(12, SideSwapPolicy.regulationHalfLength(13));
        assertFalse(SideSwapPolicy.regulationSwap(MatchPhase.REGULATION, 12, 13));
        assertTrue(SideSwapPolicy.regulationSwap(MatchPhase.REGULATION, 13, 13));
        assertFalse(SideSwapPolicy.regulationSwap(MatchPhase.REGULATION, 14, 13));
        assertFalse(SideSwapPolicy.regulationSwap(MatchPhase.OVERTIME, 13, 13));
    }

    @Test
    void firstToEightSwapsAtStartOfRoundEight() {
        assertEquals(7, SideSwapPolicy.regulationHalfLength(8));
        assertTrue(SideSwapPolicy.regulationSwap(MatchPhase.REGULATION, 8, 8));
        assertFalse(SideSwapPolicy.regulationSwap(MatchPhase.REGULATION, 9, 8));
    }

    @Test
    void overtimeSwapsAtPeriodStartAndAfterThree() {
        assertTrue(SideSwapPolicy.overtimeSwap(MatchPhase.OVERTIME, 1, 0));
        assertFalse(SideSwapPolicy.overtimeSwap(MatchPhase.OVERTIME, 1, 1));
        assertFalse(SideSwapPolicy.overtimeSwap(MatchPhase.OVERTIME, 1, 2));
        assertTrue(SideSwapPolicy.overtimeSwap(MatchPhase.OVERTIME, 1, 3));
        assertTrue(SideSwapPolicy.overtimeSwap(MatchPhase.OVERTIME, 2, 0));
        assertFalse(SideSwapPolicy.overtimeSwap(MatchPhase.REGULATION, 1, 0));
    }
}
