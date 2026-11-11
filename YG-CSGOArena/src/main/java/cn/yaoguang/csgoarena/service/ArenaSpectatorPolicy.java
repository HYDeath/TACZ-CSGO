package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;

/** Competitive spectate: dead players may only attach to a living teammate. */
public final class ArenaSpectatorPolicy {
    private ArenaSpectatorPolicy() {}

    public static boolean canAttach(Team viewerTeam, Team targetTeam, boolean targetAlive) {
        if (!targetAlive || viewerTeam == null || targetTeam == null) return false;
        if (viewerTeam == Team.SPECTATOR || targetTeam == Team.SPECTATOR) return false;
        return viewerTeam == targetTeam;
    }
}
