package cn.yaoguang.csgoarena.domain;

/**
 * CS2 half and overtime timing.
 *
 * <p>Regulation is first-to-N (default 13). Each half is {@code N - 1} rounds,
 * so the teams change sides once {@code N - 1} rounds are played (after 12).
 * An MR3 overtime starts on the side the teams already play and changes sides
 * after its third round; money and equipment start over in both cases.
 *
 * <p>Everything counts <em>completed</em> rounds. A round an admin voided has a
 * round number but no result, so round numbers cannot be used here.
 */
public final class SideSwapPolicy {
    /** Rounds of one overtime half (MR3). */
    public static final int OVERTIME_HALF = 3;

    private SideSwapPolicy() {
    }

    /** What the next round starts, given what has been played so far. */
    public static HalfStart halfStart(MatchPhase phase, int completedRounds,
                                      int regulationTargetWins, int overtimeRoundInBlock,
                                      boolean changesSides) {
        if (phase == MatchPhase.REGULATION) {
            int half = regulationHalfLength(regulationTargetWins);
            return changesSides && half > 0 && completedRounds == half ? HalfStart.SWAP_SIDES : HalfStart.NONE;
        }
        if (phase == MatchPhase.OVERTIME) {
            if (overtimeRoundInBlock == 0) return HalfStart.KEEP_SIDES;
            if (changesSides && overtimeRoundInBlock == OVERTIME_HALF) return HalfStart.SWAP_SIDES;
        }
        return HalfStart.NONE;
    }

    public static int regulationHalfLength(int regulationTargetWins) {
        return Math.max(0, regulationTargetWins - 1);
    }
}
