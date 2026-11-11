package cn.yaoguang.csgoarena.domain;

/**
 * CS2 half / overtime side-switch timing.
 *
 * <p>Regulation is first-to-N (default 13). Each half is {@code N - 1} rounds,
 * so sides switch at the start of round {@code N} (after 12, start of 13).
 * Overtime MR3 switches at the start of each OT period and again after 3 rounds.
 */
public final class SideSwapPolicy {
    private SideSwapPolicy() {
    }

    public static boolean regulationSwap(MatchPhase phase, int newRoundNumber, int regulationTargetWins) {
        return phase == MatchPhase.REGULATION
                && regulationTargetWins > 0
                && newRoundNumber == regulationTargetWins;
    }

    public static boolean overtimeSwap(MatchPhase phase, int overtimeRoundInBlock) {
        return overtimeSwap(phase, 1, overtimeRoundInBlock);
    }

    public static boolean overtimeSwap(MatchPhase phase, int overtimeIndex, int overtimeRoundInBlock) {
        if (phase != MatchPhase.OVERTIME) return false;
        if (overtimeRoundInBlock == 3) return true;
        return overtimeRoundInBlock == 0 && overtimeIndex >= 1;
    }

    public static int regulationHalfLength(int regulationTargetWins) {
        return Math.max(0, regulationTargetWins - 1);
    }
}
