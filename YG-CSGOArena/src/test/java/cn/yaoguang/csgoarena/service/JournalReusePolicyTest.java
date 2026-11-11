package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JournalReusePolicyTest {

    @Test
    void blankIncomingMatchIdStillBelongsToStoredJournal() {
        assertTrue(JournalReusePolicy.belongsTo("match-1", ""));
        assertTrue(JournalReusePolicy.belongsTo("match-1", null));
        assertTrue(JournalReusePolicy.belongsTo("match-1", "match-1"));
        assertFalse(JournalReusePolicy.belongsTo("match-1", "match-2"));
    }

    @Test
    void existingJournalIsAlwaysRetargeted() {
        assertTrue(JournalReusePolicy.retargetInsteadOfRecapture(true));
        assertFalse(JournalReusePolicy.retargetInsteadOfRecapture(false));
    }

    @Test
    void kitInventoryWithoutJournalMustNotBecomeASnapshot() {
        assertTrue(JournalReusePolicy.refuseKitCapture(false, true));
        assertFalse(JournalReusePolicy.refuseKitCapture(true, true));
        assertFalse(JournalReusePolicy.refuseKitCapture(false, false));
    }

    @Test
    void missingHistoryFallsBackToStrippingLeftoverKit() {
        assertTrue(JournalReusePolicy.stripKitThenCaptureRemainder(false));
        assertFalse(JournalReusePolicy.stripKitThenCaptureRemainder(true));
    }
}
