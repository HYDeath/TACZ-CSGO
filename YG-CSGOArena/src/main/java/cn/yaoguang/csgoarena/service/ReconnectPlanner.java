package cn.yaoguang.csgoarena.service;

/**
 * Pure decision for how a claimed reconnect ticket is applied.
 *
 * <ul>
 *   <li>{@link Plan#REJOIN_ALIVE}: the exact round the player left is still
 *       running and the ticket says they were alive — restore their round
 *       life, position and current-round loadout.</li>
 *   <li>{@link Plan#SPECTATE_UNTIL_NEXT_ROUND}: the player died this round or
 *       the round has moved on — they may only spectate; the normal next-round
 *       start flow (spawn, loadout, adventure mode) picks them up.</li>
 *   <li>{@link Plan#REJECT}: the ticket no longer matches the live match; the
 *       claim is consumed and the player's original inventory is restored.</li>
 * </ul>
 */
public final class ReconnectPlanner {
    public enum Plan { REJOIN_ALIVE, SPECTATE_UNTIL_NEXT_ROUND, REJECT }

    private ReconnectPlanner() {}

    public static Plan decide(boolean roomMatches, boolean matchMatches, boolean liveOrRoundEnd,
                              boolean sameRound, boolean ticketAlive) {
        if (!roomMatches || !matchMatches || !liveOrRoundEnd) return Plan.REJECT;
        if (sameRound && ticketAlive) return Plan.REJOIN_ALIVE;
        return Plan.SPECTATE_UNTIL_NEXT_ROUND;
    }
}
