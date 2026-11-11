package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomState;

/**
 * After the journal file is written, apply match hands only if the player
 * is still supposed to enter this room. A lobby abort must not clear packs.
 */
public final class FieldEnterContinuePolicy {
    private FieldEnterContinuePolicy() {
    }

    public static boolean applyHands(boolean online, boolean inSession, RoomState state,
                                     boolean matchIdMatches) {
        if (!online || !inSession || state == null || state == RoomState.LOBBY) {
            return false;
        }
        return matchIdMatches
                || state == RoomState.STARTING
                || state == RoomState.LIVE
                || state == RoomState.ROUND_END;
    }
}
