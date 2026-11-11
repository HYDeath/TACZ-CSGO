package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FieldCapturePolicyTest {

    @Test
    void journalWithoutFieldMarkStillNeedsSpawn() {
        assertFalse(FieldCapturePolicy.needsCapture(false, true, true, false));
        assertTrue(FieldCapturePolicy.needsFieldSpawn(false));
        assertFalse(FieldCapturePolicy.needsFieldSpawn(true));
    }

    @Test
    void firstEntryNeedsCaptureUntilJournalOrFieldMarkExists() {
        assertTrue(FieldCapturePolicy.needsEntry(false, false, false));
        assertFalse(FieldCapturePolicy.needsEntry(false, true, false));
        assertFalse(FieldCapturePolicy.needsEntry(false, true, true));
        assertFalse(FieldCapturePolicy.needsEntry(true, false, false));
    }

    @Test
    void onlyStartingBlocksForAllOrNothingCapture() {
        assertTrue(FieldCapturePolicy.blockForInitialCapture(RoomState.STARTING, true));
        assertFalse(FieldCapturePolicy.blockForInitialCapture(RoomState.STARTING, false));
        assertFalse(FieldCapturePolicy.blockForInitialCapture(RoomState.ROUND_END, true));
        assertFalse(FieldCapturePolicy.blockForInitialCapture(RoomState.LIVE, true));
        assertFalse(FieldCapturePolicy.blockForInitialCapture(RoomState.LOBBY, true));
    }

    @Test
    void successfulCaptureDuringRoundEndMustNotCancelMatch() {
        assertFalse(FieldCapturePolicy.abortStart(RoomState.ROUND_END, true, null));
        assertFalse(FieldCapturePolicy.abortStart(RoomState.LIVE, true, null));
        assertFalse(FieldCapturePolicy.abortStart(RoomState.STARTING, true, null));
    }

    @Test
    void alreadyEnteredCombatantDoesNotLookLikeMissingJournal() {
        assertFalse(FieldCapturePolicy.needsEntry(true, false, false));
        assertFalse(FieldCapturePolicy.blockForInitialCapture(RoomState.ROUND_END,
                FieldCapturePolicy.needsEntry(true, false, false)));
    }

    @Test
    void foreignOwnedCombatantDoesNotNeedCsgoJournal() {
        assertFalse(FieldCapturePolicy.needsEntry(false, false, false, true));
        assertFalse(FieldCapturePolicy.blockForInitialCapture(RoomState.ROUND_END,
                FieldCapturePolicy.needsEntry(false, false, false, true)));
    }

    @Test
    void liveFieldNeverAbortsForMissingJournal() {
        assertFalse(FieldCapturePolicy.abortStart(RoomState.STARTING, false, null, true));
        assertFalse(FieldCapturePolicy.abortStart(RoomState.ROUND_END, false, null, true));
    }

    @Test
    void startAbortsOnlyWhileStartingAndNobodyCaptured() {
        assertTrue(FieldCapturePolicy.abortStart(RoomState.STARTING, false, null));
        assertTrue(FieldCapturePolicy.abortStart(RoomState.STARTING, true, new RuntimeException("io")));
        assertFalse(FieldCapturePolicy.abortStart(RoomState.STARTING, true, null));
        assertFalse(FieldCapturePolicy.abortStart(RoomState.ROUND_END, false, null));
        assertFalse(FieldCapturePolicy.abortStart(RoomState.ROUND_END, false, new RuntimeException("io")));
    }
}
