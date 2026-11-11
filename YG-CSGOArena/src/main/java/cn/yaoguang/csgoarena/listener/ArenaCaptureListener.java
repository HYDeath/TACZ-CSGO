package cn.yaoguang.csgoarena.listener;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ArenaCaptureListener implements Listener {
    private final CsgoArenaPlugin plugin;
    private final Map<UUID, Capture> captures = new ConcurrentHashMap<>();

    public ArenaCaptureListener(CsgoArenaPlugin plugin) {
        this.plugin = plugin;
    }

    public void begin(Player player, String arenaId, String target) {
        captures.put(player.getUniqueId(), new Capture(arenaId, target, null));
        player.sendMessage("§e[Arena] 请点击要保存的方块位置，然后在聊天栏输入 §a确认 §e或 §c取消§e。");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        Capture capture = captures.get(event.getPlayer().getUniqueId());
        if (capture == null) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.LEFT_CLICK_BLOCK) return;
        if (event.getClickedBlock() == null) return;
        event.setCancelled(true);
        Location location = event.getClickedBlock().getLocation().add(0.5, 1.0, 0.5);
        captures.put(event.getPlayer().getUniqueId(), capture.withLocation(location));
        event.getPlayer().sendMessage("§a[Arena] 已选中位置 §f" + location.getBlockX() + ", "
                + location.getBlockY() + ", " + location.getBlockZ() + "§a。输入 §f确认 §a保存，或 §c取消§a 重选。");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Capture capture = captures.get(event.getPlayer().getUniqueId());
        if (capture == null) return;
        String message = event.getMessage().trim();
        if (!message.equalsIgnoreCase("确认") && !message.equalsIgnoreCase("取消")) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            if (message.equalsIgnoreCase("取消")) {
                captures.remove(player.getUniqueId());
                player.sendMessage("§c[Arena] 已取消点位编辑。");
                return;
            }
            Capture latest = captures.get(player.getUniqueId());
            if (latest == null || latest.location() == null) {
                player.sendMessage("§c[Arena] 还没有选择方块，请先点击一个位置。");
                return;
            }
            save(player, latest);
            captures.remove(player.getUniqueId());
            var client = plugin.getArenaClientPort();
            String coord = latest.location().getBlockX() + "," + latest.location().getBlockY() + "," + latest.location().getBlockZ();
            if (client != null) client.openScreen(player, "admin", "已保存点位: " + latest.target().toUpperCase(java.util.Locale.ROOT) + " @ " + coord);
        });
    }

    private void save(Player player, Capture capture) {
        Location loc = capture.location();
        String target = capture.target().toUpperCase(java.util.Locale.ROOT);
        var drafts = plugin.getDraftService();
        String arenaId = capture.arenaId().toLowerCase(java.util.Locale.ROOT);
        var draft = drafts.draft(arenaId, player.getUniqueId());
        if (draft == null) {
            draft = drafts.begin(player, arenaId, loc.getWorld().getName());
        }
        if (draft == null || !draft.id().equalsIgnoreCase(arenaId)) {
            player.sendMessage("§c[Arena] 没有该地图的编辑锁，请先在管理台点击编辑。");
            return;
        }
        var point = new cn.yaoguang.csgoarena.domain.RoomDraft.Point(
                loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(),
                player.getLocation().getYaw(), player.getLocation().getPitch());
        String error = draft.applyPoint(target, point);
        if (error != null) {
            player.sendMessage("§c[Arena] " + error);
            return;
        }
        drafts.persist(draft);
        player.sendMessage("§a[Arena] 草稿 §f" + draft.id() + " §a已记录 §f" + target
                + " §7(" + draft.checklist() + "§7)");
    }

    private record Capture(String arenaId, String target, Location location) {
        Capture withLocation(Location value) {
            return new Capture(arenaId, target, value);
        }
    }
}
