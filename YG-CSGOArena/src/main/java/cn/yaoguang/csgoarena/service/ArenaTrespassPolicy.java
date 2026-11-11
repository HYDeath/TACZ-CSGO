package cn.yaoguang.csgoarena.service;

/**
 * Idle /back into a published CSGO map (or any room AABB) becomes spectator.
 * Match combatants and map-editing admins are never locked. Inventory is never
 * touched here — that belongs to match enter() only.
 */
public final class ArenaTrespassPolicy {
    public enum Action { LOCK, UNLOCK, FORGET }

    private ArenaTrespassPolicy() {}

    public static Action decide(boolean admin, boolean participant, boolean liveMatch, boolean insideSite) {
        if (admin) return Action.UNLOCK;
        if (participant && liveMatch) return Action.FORGET;
        if (participant) return Action.UNLOCK;
        return insideSite ? Action.LOCK : Action.UNLOCK;
    }

    public static boolean liveMatch(String state) {
        return "STARTING".equals(state) || "LIVE".equals(state) || "ROUND_END".equals(state);
    }
}
