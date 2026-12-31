package cn.yaoguang.csgoarena.service;

/**
 * Match start may overlap an in-flight prepare/restore. Wait longer than
 * the restore retry budget so the last one or two joiners are not failed
 * after 1.25s and do not veto the whole room.
 */
public final class FieldEnterWaitPolicy {
    public static final int MAX_ATTEMPTS = 24;
    public static final long RETRY_TICKS = 5L;
    /** Whoever leaves while his inventory is still being saved waits until that is done, up to a minute. */
    public static final int LEAVE_ATTEMPTS = 240;

    private FieldEnterWaitPolicy() {
    }

    public static boolean attemptAllowed(int attempt) {
        return attempt >= 1 && attempt <= MAX_ATTEMPTS;
    }
}
