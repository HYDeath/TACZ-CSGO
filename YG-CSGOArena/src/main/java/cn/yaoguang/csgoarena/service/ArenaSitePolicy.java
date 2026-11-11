package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.storage.InventorySnapshotStore;
import cn.yaoguang.csgoarena.storage.InventorySnapshotStore.State;

/**
 * Inventory lease for a CSGO site: capture the survival backpack once on
 * first field entry. Restore on leave / timeout / room close. The only
 * exception is a still-valid 30s reconnect ticket, which resumes the match.
 */
public final class ArenaSitePolicy {
    public enum JoinAction { RESTORE, RECONNECT, KEEP, STRIP_KIT }

    private ArenaSitePolicy() {
    }

    public static JoinAction onJoin(boolean needsRestore,
                                    boolean snapshotActive,
                                    boolean roomPresent,
                                    boolean disconnected,
                                    boolean reconnectAllowed,
                                    boolean liveOrRoundEnd,
                                    boolean insideSite) {
        boolean hasJournal = needsRestore || snapshotActive;
        if (hasJournal && insideSite
                && roomPresent && disconnected && reconnectAllowed && liveOrRoundEnd && snapshotActive) {
            return JoinAction.RECONNECT;
        }
        if (hasJournal) return JoinAction.RESTORE;
        return JoinAction.STRIP_KIT;
    }

    /**
     * Journals with a stored site AABB stay {@link State#ACTIVE} across
     * restarts. Old journals without bounds still escalate so login restores.
     */
    public static State escalateOnStartup(State state, boolean hasSiteBounds) {
        return InventorySnapshotStore.escalateOnStartup(state, hasSiteBounds);
    }

    public static boolean keepJournalOnQuit(boolean insideSite) {
        return insideSite;
    }

    /**
     * Live / round-end combatants stay leased even if a spectator cam, bomb
     * cam, or admin teleport briefly leaves the AABB. Restore is for orphans
     * and players who already left the match.
     */
    public static boolean restoreOnSiteLeave(boolean hasPending, boolean liveMatchParticipant) {
        return hasPending && !liveMatchParticipant;
    }
}
