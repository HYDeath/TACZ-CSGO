package cn.yaoguang.csgoarena.port;

import org.bukkit.entity.Player;

public interface ArenaClientPort {
    void sendSnapshot(Player player, String view, String message, boolean openRequested);

    default void sendSnapshot(Player player, String view, String message) {
        sendSnapshot(player, view, message, false);
    }

    default void sendSnapshot(Player player, String message) {
        sendSnapshot(player, "", message, false);
    }

    default void openScreen(Player player, String view, String message) {
        sendSnapshot(player, view, message, true);
    }

    default void sendMatchHud(Player player, cn.yaoguang.csgoarena.domain.MatchHudSnapshot hud) {}

    /** @return false when this player's client has no kill feed and needs the line in the chat */
    default boolean sendKill(Player player, cn.yaoguang.csgoarena.domain.KillFeedEntry kill) { return false; }

    /**
     * Whether this player's client plays matches with the fixed recoil patterns, bursts and the kill
     * feed. An older one would play with the weaker recoil of its gun pack. A Bridge that cannot
     * tell says yes, so nobody is turned away because of it.
     */
    default boolean hasMatchClient(Player player) { return true; }

    /**
     * The room or map rules for the client's own screens.
     *
     * @param open whether the rules screen opens now
     * @return false when the client has no such screen and needs the chest menu
     */
    default boolean sendRoom(Player player, cn.yaoguang.csgoarena.domain.RoomView room, boolean open) { return false; }

    /** @return false when this player's client has no panel for it and needs a title */
    default boolean sendRoundResult(Player player, cn.yaoguang.csgoarena.domain.RoundResult result) { return false; }

    /** @return false when this player's client has no panel for it and needs a title */
    default boolean sendMatchResult(Player player, cn.yaoguang.csgoarena.domain.MatchResult result) { return false; }

    /**
     * The money of this player. May be called often; only a change goes to the client.
     *
     * @return false when this player's client does not show what a kill paid
     */
    default boolean sendMoney(Player player, int balance) { return false; }

    /**
     * Breaks, timeouts and votes. May be called often; only a change goes to the client.
     *
     * @return false when this player's client does not show them and needs a line
     */
    default boolean sendCalls(Player player, cn.yaoguang.csgoarena.domain.MatchCallsSnapshot calls) { return false; }

    /** What the player and the enemies did to each other, after a round. May be called often; only a change goes to the client. */
    default void sendDamageReport(Player player, cn.yaoguang.csgoarena.domain.DamageReport report) {}

    /** What somebody who has just died and the killer have done to each other. */
    default void sendDeathDamage(Player victim, cn.yaoguang.csgoarena.domain.DamageReport.Line killer) {}

    /** May be called often; only what differs from the last time goes to the client. */
    default void sendMatchDetails(Player player, cn.yaoguang.csgoarena.domain.MatchDetailsSnapshot details) {}
}
