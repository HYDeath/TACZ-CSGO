package cn.yaoguang.csgoarena.service;

/**
 * Bounded exponential backoff for inventory restore attempts.
 *
 * <p>Attempts are 1-based and include the initial attempt. After the final
 * attempt fails the journal stays {@code RESTORE_PENDING}, so the next login
 * (or an admin-triggered reconcile) starts a fresh attempt sequence — nothing
 * is ever lost by giving up here.
 */
public final class RestoreRetryPolicy {
    public static final int MAX_ATTEMPTS = 5;
    private static final long BASE_DELAY_TICKS = 20L;
    private static final long MAX_DELAY_TICKS = 20L * 30;

    private RestoreRetryPolicy() {}

    /** Whether the given 1-based attempt number is allowed to run. */
    public static boolean attemptAllowed(int attempt) {
        return attempt >= 1 && attempt <= MAX_ATTEMPTS;
    }

    /** Delay in ticks before the retry that follows the given failed attempt. */
    public static long delayTicksAfter(int failedAttempt) {
        int shift = Math.min(Math.max(failedAttempt - 1, 0), 10);
        return Math.min(BASE_DELAY_TICKS << shift, MAX_DELAY_TICKS);
    }
}
