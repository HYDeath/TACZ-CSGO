package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;

/** Pure join / mid-join / lobby-GUI rules. Default mid-join is allowed. */
public final class RoomJoinPolicy {
    private RoomJoinPolicy() {}

    public static Team autoPlayTeam(long tCount, long ctCount) {
        return tCount <= ctCount ? Team.T : Team.CT;
    }

    public static boolean playJoinable(boolean lobbyOrStarting, boolean liveOrRoundEnd,
                                       boolean allowMidJoin, boolean full) {
        return playJoinable(lobbyOrStarting, liveOrRoundEnd, allowMidJoin, full, false);
    }

    public static boolean playJoinable(boolean lobbyOrStarting, boolean liveOrRoundEnd,
                                       boolean allowMidJoin, boolean full, boolean staked) {
        if (full) return false;
        if (lobbyOrStarting) return true;
        if (staked) return false;
        return liveOrRoundEnd && allowMidJoin;
    }

    /** Combatants in a running match close the lobby; watchers keep it so they can leave. */
    public static boolean closeLobbyGui(boolean matchPresent, boolean spectatorTeam) {
        return matchPresent && !spectatorTeam;
    }
}
