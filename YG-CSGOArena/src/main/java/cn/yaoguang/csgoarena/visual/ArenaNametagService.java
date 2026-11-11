package cn.yaoguang.csgoarena.visual;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Hides overhead names (vanilla + TAB) while a player is in a CSGO match so
 * nearby TAB labels cannot leak positions the way Xaero radar would.
 */
public final class ArenaNametagService {
    private static final String TEAM_NAME = "yg_csgo_hide";
    private final Logger log;
    private final java.util.Set<UUID> hidden = ConcurrentHashMap.newKeySet();

    public ArenaNametagService(Plugin plugin) {
        this.log = plugin.getLogger();
    }

    public void hide(Player player) {
        if (player == null || !player.isOnline()) return;
        hidden.add(player.getUniqueId());
        player.setCustomNameVisible(false);
        applyVanillaTeam(player, true);
        applyTab(player, true);
    }

    public void show(Player player) {
        if (player == null) return;
        hidden.remove(player.getUniqueId());
        if (!player.isOnline()) return;
        player.setCustomNameVisible(true);
        applyVanillaTeam(player, false);
        applyTab(player, false);
    }

    public void forget(UUID playerId) {
        if (playerId != null) hidden.remove(playerId);
    }

    public boolean hidden(UUID playerId) {
        return playerId != null && hidden.contains(playerId);
    }

    private void applyVanillaTeam(Player player, boolean hide) {
        try {
            Scoreboard board = Bukkit.getScoreboardManager() == null
                    ? null : Bukkit.getScoreboardManager().getMainScoreboard();
            if (board == null) return;
            Team team = board.getTeam(TEAM_NAME);
            if (team == null) {
                team = board.registerNewTeam(TEAM_NAME);
                team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
                team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
                team.setCanSeeFriendlyInvisibles(false);
            }
            String entry = player.getName();
            if (hide) team.addEntry(entry);
            else team.removeEntry(entry);
        } catch (RuntimeException | LinkageError error) {
            log.fine("[Arena] Vanilla nametag team skipped: " + error.getMessage());
        }
    }

    private void applyTab(Player player, boolean hide) {
        try {
            Class<?> apiClass = Class.forName("me.neznamy.tab.api.TabAPI");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            if (api == null) return;
            Method getPlayer = apiClass.getMethod("getPlayer", UUID.class);
            Object tabPlayer = getPlayer.invoke(api, player.getUniqueId());
            if (tabPlayer == null) return;
            Object manager = apiClass.getMethod("getNameTagManager").invoke(api);
            if (manager == null) return;
            String[] methods = hide
                    ? new String[]{"hideNameTag", "hideNametag", "hideNameTagFromAll"}
                    : new String[]{"showNameTag", "showNametag", "showNameTagFromAll"};
            Class<?> tabPlayerType = Class.forName("me.neznamy.tab.api.TabPlayer");
            boolean applied = false;
            for (String method : methods) {
                try {
                    manager.getClass().getMethod(method, tabPlayerType).invoke(manager, tabPlayer);
                    applied = true;
                    break;
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (!applied) {
                try {
                    manager.getClass().getMethod(hide ? "hideNameTag" : "showNameTag",
                            tabPlayerType, boolean.class).invoke(manager, tabPlayer, true);
                    applied = true;
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (!applied) {
                log.fine("[Arena] TAB nametag methods not found on this TAB version");
            }
        } catch (ClassNotFoundException ignored) {
            // TAB is optional.
        } catch (ReflectiveOperationException | LinkageError error) {
            log.fine("[Arena] TAB nametag hook skipped: " + error.getMessage());
        }
    }
}
