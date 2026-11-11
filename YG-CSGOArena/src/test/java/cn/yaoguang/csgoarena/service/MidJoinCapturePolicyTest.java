package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MidJoinCapturePolicyTest {

    @Test
    void defusalLivePlayMustCaptureBeforeWatch() {
        assertTrue(MidJoinCapturePolicy.mustCaptureBeforeWatch(true, true));
        assertFalse(MidJoinCapturePolicy.mustCaptureBeforeWatch(true, false));
        assertFalse(MidJoinCapturePolicy.mustCaptureBeforeWatch(false, true));
    }

    @Test
    void watchIsForbiddenUntilJournalExists() {
        assertFalse(MidJoinCapturePolicy.allowWatchAfterCapture(false));
        assertTrue(MidJoinCapturePolicy.allowWatchAfterCapture(true));
    }

    @Test
    void spectatorWithoutJournalMustRevealHomeFirst() {
        assertTrue(MidJoinCapturePolicy.revealHomeBeforeCapture(true, false));
        assertFalse(MidJoinCapturePolicy.revealHomeBeforeCapture(true, true));
        assertFalse(MidJoinCapturePolicy.revealHomeBeforeCapture(false, false));
    }
}
