package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundPhase;

/**
 * Pure decision for how a claimed reconnect ticket is applied.
 *
 * <ul>
 *   <li>{@link Plan#REJOIN_ALIVE}: still the freeze time the player left in —
 *       they keep life, position and loadout.</li>
 *   <li>{@link Plan#JOIN_FREEZE}: a later round is in freeze time — they spawn
 *       and play it like everybody else.</li>
 *   <li>{@link Plan#RESPAWN}: team deathmatch — they respawn at once.</li>
 *   <li>{@link Plan#SPECTATE_UNTIL_NEXT_ROUND}: the round is being fought.
 *       Leaving it costs the life, as in CS2, so nobody can save themselves by
 *       pulling the plug; the next round start picks them up.</li>
 *   <li>{@link Plan#REJECT}: the ticket no longer matches the live match; the
 *       claim is consumed and the player's original inventory is restored.</li>
 * </ul>
 */
public final class ReconnectPlanner {
    public enum Plan { REJOIN_ALIVE, JOIN_FREEZE, RESPAWN, SPECTATE_UNTIL_NEXT_ROUND, REJECT }

    private ReconnectPlanner() {}

    public static Plan decide(boolean roomMatches, boolean matchMatches, boolean liveOrRoundEnd,
                              boolean sameRound, boolean ticketAlive,
                              RoundPhase phase, boolean deathmatch) {
        if (!roomMatches || !matchMatches || !liveOrRoundEnd) return Plan.REJECT;
        if (deathmatch) return Plan.RESPAWN;
        if (phase != RoundPhase.FREEZE) return Plan.SPECTATE_UNTIL_NEXT_ROUND;
        if (!sameRound) return Plan.JOIN_FREEZE;
        return ticketAlive ? Plan.REJOIN_ALIVE : Plan.SPECTATE_UNTIL_NEXT_ROUND;
    }
}
