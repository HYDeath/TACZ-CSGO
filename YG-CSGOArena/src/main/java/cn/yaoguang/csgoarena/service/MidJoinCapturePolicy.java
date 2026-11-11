package cn.yaoguang.csgoarena.service;

/**
 * Defusal mid-join must snapshot the survival pack before SPECTATOR / CMI
 * swaps the live inventory. Watch mode is allowed only after that journal
 * exists. Field spawn stays a separate step on the next freeze.
 */
public final class MidJoinCapturePolicy {
    private MidJoinCapturePolicy() {}

    public static boolean mustCaptureBeforeWatch(boolean livePlayJoin, boolean defusal) {
        return livePlayJoin && defusal;
    }

    public static boolean allowWatchAfterCapture(boolean captured) {
        return captured;
    }

    public static boolean revealHomeBeforeCapture(boolean alreadySpectator, boolean hasJournal) {
        return alreadySpectator && !hasJournal;
    }
}
