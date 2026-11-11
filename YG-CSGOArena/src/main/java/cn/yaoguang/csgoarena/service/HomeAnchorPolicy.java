package cn.yaoguang.csgoarena.service;

import org.bukkit.GameMode;

/** Pre-match location/mode captured at room join, never SPECTATOR from map trespass. */
public final class HomeAnchorPolicy {
    private HomeAnchorPolicy() {}

    public static GameMode playable(GameMode mode) {
        return GameMode.valueOf(playableName(mode == null ? null : mode.name()));
    }

    static String playableName(String mode) {
        if (mode == null || mode.isBlank() || "SPECTATOR".equalsIgnoreCase(mode)) return "SURVIVAL";
        return mode;
    }
}
