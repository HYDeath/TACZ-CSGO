package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Backend PAPI values forwarded by TAB-Bridge to Velocity TAB.
 * What a match gives to the player list is in {@link TabValues}.
 * Velocity {@code scoreboard-teams.invisible-nametags: "%csgo_in_match%=yes"}.
 */
public final class ArenaPapiExpansion extends PlaceholderExpansion {
    private final CsgoArenaPlugin plugin;

    public ArenaPapiExpansion(CsgoArenaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "csgo";
    }

    @Override
    public @NotNull String getAuthor() {
        return "yaoguang";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onPlaceholderRequest(Player player, @NotNull String params) {
        if (player == null) return "";
        if ("in_match".equalsIgnoreCase(params) || "hide_nametag".equalsIgnoreCase(params)) {
            return plugin.getNametags() != null && plugin.getNametags().hidden(player.getUniqueId())
                    ? "yes" : "no";
        }
        return plugin.getTabValues() == null ? null : plugin.getTabValues().value(player.getUniqueId(), params);
    }
}
