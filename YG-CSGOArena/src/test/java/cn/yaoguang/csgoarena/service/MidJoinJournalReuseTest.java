package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kick / new matchId / blank matchId must retarget, never write a second kit journal. */
class MidJoinJournalReuseTest {

    @Test
    void kickOrNewMatchKeepsTheFirstJournal() {
        assertTrue(JournalReusePolicy.belongsTo("match-open", ""));
        assertFalse(JournalReusePolicy.belongsTo("match-open", "match-reopen"));
        assertTrue(JournalReusePolicy.retargetInsteadOfRecapture(true),
                "a new matchId still retargets the unpaid journal");
        assertFalse(FieldCapturePolicy.needsCapture(false, true, false, false));
        assertTrue(JournalReusePolicy.refuseKitCapture(false, true));
    }
}
