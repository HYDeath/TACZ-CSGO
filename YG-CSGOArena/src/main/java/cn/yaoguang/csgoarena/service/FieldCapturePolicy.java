package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomState;

/**
 * First-field backpack capture runs while the room is {@link RoomState#STARTING}.
 * The match aborts only when nobody captured. One or two failed journals
 * must not cancel combatants who already saved. Later rounds must not
 * recapture everyone or treat a missing journal as "save failed, cancel".
 */
public final class FieldCapturePolicy {
    private FieldCapturePolicy() {
    }

    public static boolean needsEntry(boolean alreadyEntered, boolean hasActiveSnapshot, boolean journalBelongsTo) {
        return needsCapture(alreadyEntered, hasActiveSnapshot, journalBelongsTo, false);
    }

    /**
     * Practice/Duels already own the survival pack. Those combatants must not
     * look like a missing CSGO journal or the next freeze will recapture/abort.
     */
    public static boolean needsEntry(boolean alreadyEntered, boolean hasActiveSnapshot,
                                     boolean journalBelongsTo, boolean foreignOwned) {
        return needsCapture(alreadyEntered, hasActiveSnapshot, journalBelongsTo, foreignOwned);
    }

    public static boolean needsCapture(boolean alreadyEntered, boolean hasActiveSnapshot,
                                       boolean journalBelongsTo, boolean foreignOwned) {
        if (alreadyEntered || foreignOwned || hasActiveSnapshot) return false;
        return !journalBelongsTo;
    }

    /** Mid-join may already have a journal; they still need the first combatant spawn. */
    public static boolean needsFieldSpawn(boolean alreadyEntered) {
        return !alreadyEntered;
    }

    public static boolean blockForInitialCapture(RoomState state, boolean anyNeedsEntry) {
        return state == RoomState.STARTING && anyNeedsEntry;
    }

    public static boolean abortStart(RoomState state, boolean entered, Throwable error) {
        return abortStart(state, entered, error, false);
    }

    public static boolean abortStart(RoomState state, boolean entered, Throwable error, boolean fieldAlreadyReady) {
        if (fieldAlreadyReady || state != RoomState.STARTING) return false;
        return error != null || !entered;
    }
}
