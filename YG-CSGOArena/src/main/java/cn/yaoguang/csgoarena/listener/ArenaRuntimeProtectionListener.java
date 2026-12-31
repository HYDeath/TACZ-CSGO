package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.service.ArenaCommandPolicy;
import org.bukkit.GameMode;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

public final class ArenaRuntimeProtectionListener implements Listener {
    private final CsgoArenaPlugin plugin;

    public ArenaRuntimeProtectionListener(CsgoArenaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.getPlayerLifecycle().isArenaControlled(event.getPlayer().getUniqueId())) return;
        String message = event.getMessage();
        if (ArenaCommandPolicy.isLeave(message)) {
            event.setCancelled(true);
            plugin.getArenaListener().leaveRoom(event.getPlayer());
            return;
        }
        if (!ArenaCommandPolicy.allowedDuringMatch(message,
                cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(event.getPlayer()))) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§c[Arena] 对局中只能使用 CSGO 退出/界面命令。");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(BlockBreakEvent event) {
        if (plugin.getPlayerLifecycle().isArenaControlled(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlace(BlockPlaceEvent event) {
        if (plugin.getPlayerLifecycle().isArenaControlled(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    public static void lockPlayer(org.bukkit.entity.Player player) {
        player.setGameMode(GameMode.ADVENTURE);
        player.setAllowFlight(false);
        player.setFlying(false);
    }
}
