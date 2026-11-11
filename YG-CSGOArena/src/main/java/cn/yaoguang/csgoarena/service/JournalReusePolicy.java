package cn.yaoguang.csgoarena.service;

/**
 * An existing CSGO journal is the survival pack. Mid-join, kick, or a new
 * matchId must retarget it — never recapture the live arena kit.
 */
public final class JournalReusePolicy {
    private JournalReusePolicy() {
    }

    public static boolean belongsTo(String storedMatchId, String incomingMatchId) {
        if (incomingMatchId == null || incomingMatchId.isBlank()) return true;
        return incomingMatchId.equals(storedMatchId);
    }

    public static boolean retargetInsteadOfRecapture(boolean hasJournal) {
        return hasJournal;
    }

    public static boolean refuseKitCapture(boolean hasJournal, boolean inventoryLooksLikeKit) {
        return !hasJournal && inventoryLooksLikeKit;
    }

    /** History missing: strip leftover kit tags, then capture whatever remains. */
    public static boolean stripKitThenCaptureRemainder(boolean historyReactivated) {
        return !historyReactivated;
    }
}
