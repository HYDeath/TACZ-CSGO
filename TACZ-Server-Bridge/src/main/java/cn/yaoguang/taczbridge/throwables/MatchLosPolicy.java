package cn.yaoguang.taczbridge.throwables;

/**
 * Match-only enemy wall hide. Teammates stay visible; players outside a live
 * CSGO match are never hidden by this rule (survival Freecam stays intact).
 */
public final class MatchLosPolicy {
    private MatchLosPolicy() {}

    public static boolean applyMatchLos(boolean viewerCombatant, boolean targetCombatant, boolean sameTeam) {
        return viewerCombatant && targetCombatant && !sameTeam;
    }

    public static final int WALL_HIDE_STREAK = 6;
    public static final int SMOKE_HIDE_STREAK = 2;
    public static final long REVEAL_GRACE_MS = 1000L;
    public static final double MIN_HIDE_DISTANCE = 8.0;
    public static final long REVEAL_REFRESH_TICKS = 1L;

    public static boolean hideEnemy(boolean applyMatchLos, boolean allSampleRaysBlocked) {
        return applyMatchLos && allSampleRaysBlocked;
    }

    public static int nextStreak(int current, boolean blocked) {
        return blocked ? Math.max(0, current) + 1 : 0;
    }

    public static boolean shouldHideWall(int blockedStreak, double distance,
                                         long lastShownAtMs, long nowMs) {
        if (distance < MIN_HIDE_DISTANCE) return false;
        if (lastShownAtMs > 0 && nowMs - lastShownAtMs < REVEAL_GRACE_MS) return false;
        return blockedStreak >= WALL_HIDE_STREAK;
    }

    public static boolean shouldHideSmoke(int smokeStreak) {
        return smokeStreak >= SMOKE_HIDE_STREAK;
    }

    public static double maxDistance() {
        return 96.0;
    }
}
