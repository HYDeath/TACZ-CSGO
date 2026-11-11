package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundEndReason;

/**
 * Planted C4 after a CT wipe keeps ticking through the T-win announcement.
 * Bridge visuals (fuse beep) stay until {@code next-freeze} teardown.
 */
public final class RoundEndBombClearPolicy {
    private RoundEndBombClearPolicy() {}

    public static boolean clearOnFinish(RoundEndReason reason, boolean planted, boolean activePresent) {
        return !(reason == RoundEndReason.CT_ELIMINATED && planted && activePresent);
    }
}
