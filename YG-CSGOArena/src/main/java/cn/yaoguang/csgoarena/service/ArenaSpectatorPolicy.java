package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;

import java.util.List;
import java.util.UUID;

/** Competitive spectate: dead players see through a living teammate, plain watchers through any living player. */
public final class ArenaSpectatorPolicy {
    private ArenaSpectatorPolicy() {}

    /** @param everybody the room lets dead players watch the enemy too */
    public static boolean canAttach(Team viewerTeam, Team targetTeam, boolean targetAlive, boolean everybody) {
        if (!targetAlive || viewerTeam == null || targetTeam == null) return false;
        if (targetTeam == Team.SPECTATOR) return false;
        return everybody || viewerTeam == Team.SPECTATOR || viewerTeam == targetTeam;
    }

    /**
     * @param step 1 for the next one, -1 for the one before
     * @return whom to watch now, -1 when there is nobody
     */
    public static int beside(List<UUID> living, UUID current, int step) {
        if (living.isEmpty()) return -1;
        int at = current == null ? -1 : living.indexOf(current);
        if (at < 0) return step > 0 ? 0 : living.size() - 1;
        return Math.floorMod(at + step, living.size());
    }
}
