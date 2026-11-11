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
}
