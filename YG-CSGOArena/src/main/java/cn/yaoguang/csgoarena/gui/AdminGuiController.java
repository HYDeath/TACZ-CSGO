package cn.yaoguang.csgoarena.gui;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.service.MatchCoordinator;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.csgoarena.tutorial.TutorialManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/**
 * Admin chest GUI opened via {@code /csgo admin gui} (requires {@code csgo.admin}).
 *
 * <p>Shows all rooms with start/pause/resume/close controls and a tutorial
 * reload button.
 */
public final class AdminGuiController implements Listener {

    private static final String GUI_TITLE = "§4[Arena-Admin] §f房间管理";
    private static final int    GUI_ROWS  = 4; // 36 slots

    private final CsgoArenaPlugin  plugin;
    private final RoomRegistry     rooms;
    private final MatchCoordinator coordinator;
    private final TutorialManager  tutorial;

    private final Map<UUID, AdminContext> open = new java.util.concurrent.ConcurrentHashMap<>();

    public AdminGuiController(CsgoArenaPlugin plugin, RoomRegistry rooms,
                              MatchCoordinator coordinator, TutorialManager tutorial) {
        this.plugin      = plugin;
        this.rooms       = rooms;
        this.coordinator = coordinator;
        this.tutorial    = tutorial;
    }

    // ── Open ─────────────────────────────────────────────────────────────────

    public void open(Player admin) {
        Holder holder = new Holder(admin.getUniqueId());
        Inventory inv = Bukkit.createInventory(holder, GUI_ROWS * 9, GUI_TITLE);
        holder.inventory(inv);
        AdminContext ctx = new AdminContext();

        // Rows 0–1 (slots 0-17): room cards
        int slot = 0;
        for (RoomSession s : rooms.allRooms()) {
            if (slot >= 18) break;
            inv.setItem(slot, buildRoomCard(s, slot, ctx));
            slot++;
        }

        // Row 3: utility bar
        // Slot 27: reload tutorial
        inv.setItem(27, item(Material.BOOK, "§b重载教程",
                List.of("§7当前: §f玩家 " + tutorial.playerPageCount()
                        + " 页 / 管理 " + tutorial.adminPageCount() + " 页",
                        "§b点击热重载")));
        ctx.reloadTutorialSlot = 27;
        inv.setItem(28, item(Material.MAP, "§e创建/发布地图",
                List.of("§7请用 TACZ 管理界面或",
                        "§e/csgo admin draft begin <id>",
                        "§7保存点位后 publish，不要用开房间代替发地图。")));
        var draft = plugin.getDraftService() == null ? null : plugin.getDraftService().draftOf(admin.getUniqueId());
        if (draft != null) {
            inv.setItem(29, item(Material.WRITABLE_BOOK, "§a进行中的草稿",
                    List.of("§f" + draft.id(), "§7" + draft.checklist())));
        }

        // Slot 35: close GUI
        inv.setItem(35, item(Material.BARRIER, "§c关闭", List.of("§7关闭管理面板")));
        ctx.closeSlot = 35;

        open.put(admin.getUniqueId(), ctx);
        admin.openInventory(inv);
    }

    // ── Click ─────────────────────────────────────────────────────────────────

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player admin)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)
                || !holder.playerId().equals(admin.getUniqueId())) return;
        event.setCancelled(true);
        // Re-check on every click: the panel can outlive a revoked permission.
        if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(admin)) {
            open.remove(admin.getUniqueId());
            admin.closeInventory();
            return;
        }
        AdminContext ctx = open.get(admin.getUniqueId());
        if (ctx == null) return;
        int slot = event.getRawSlot();
        if (event.isRightClick()) {
            UUID closeId = ctx.cardSlots.get(slot);
            if (closeId != null) {
                admin.closeInventory();
                plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> coordinator.closeRoom(closeId));
                admin.sendMessage("§c[Arena] 房间已关闭。");
            }
            return;
        }

        if (slot == ctx.reloadTutorialSlot) {
            int n = tutorial.reload();
            admin.sendMessage("§a[Arena] 教程已重载，共 " + n + " 页。");
            admin.closeInventory();
            return;
        }
        if (slot == ctx.closeSlot) { admin.closeInventory(); return; }

        // Room-card actions
        UUID roomId = ctx.startSlots.get(slot);
        if (roomId != null) {
            final UUID startId = roomId;
            admin.closeInventory();
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                String reason = coordinator.startMatchReason(startId);
                admin.sendMessage(reason == null ? "§a[Arena] 比赛已开始。" : "§c[Arena] " + reason);
            });
            return;
        }
        roomId = ctx.pauseSlots.get(slot);
        if (roomId != null) {
            UUID finalRoomId = roomId;
            admin.closeInventory();
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                boolean ok = coordinator.pauseRoom(finalRoomId);
                admin.sendMessage(ok ? "§e[Arena] 已暂停。" : "§c[Arena] 无法暂停（比赛未进行）。");
            });
            return;
        }
        roomId = ctx.resumeSlots.get(slot);
        if (roomId != null) {
            UUID finalRoomId = roomId;
            admin.closeInventory();
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                boolean ok = coordinator.resumeRoom(finalRoomId);
                admin.sendMessage(ok ? "§a[Arena] 已恢复。" : "§c[Arena] 当前未暂停。");
            });
            return;
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player p
                && event.getView().getTopInventory().getHolder() instanceof Holder)
            open.remove(p.getUniqueId());
    }

    // ── Admin tutorial page ───────────────────────────────────────────────────

    public void sendTutorialPage(Player admin, int page) {
        tutorial.adminPage(page).ifPresentOrElse(p -> {
            admin.sendMessage("§8§m                                        §r");
            admin.sendMessage(" §c[管理教程] §e" + p.title()
                    + " §8[§7" + page + "/" + tutorial.adminPageCount() + "§8]");
            admin.sendMessage("§8§m                                        §r");
            p.lines().forEach(admin::sendMessage);
            admin.sendMessage("§8§m                                        §r");
            if (page < tutorial.adminPageCount())
                admin.sendMessage("§7下一页: §e/csgo admin help " + (page + 1));
        }, () -> admin.sendMessage("§c[Arena] 没有第 " + page + " 页。"));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private ItemStack buildRoomCard(RoomSession s, int baseSlot, AdminContext ctx) {
        boolean paused   = s.isPaused();
        boolean isLobby  = s.state() == RoomState.LOBBY || s.state() == RoomState.STARTING;
        boolean isLive   = s.state() == RoomState.LIVE || s.state() == RoomState.ROUND_END;

        Material mat = isLobby ? Material.YELLOW_WOOL : (isLive ? Material.GREEN_WOOL : Material.RED_WOOL);
        String stateStr = paused ? "§e⏸ 已暂停" : stateLabel(s.state());
        ItemStack card = item(mat, "§f" + s.def().id(),
                List.of(stateStr,
                        "§7玩家: §f" + s.activeCount() + "/" + s.def().maxPlayers(),
                        isLobby  ? "§a[左键] 开始比赛"   : "",
                        isLive && !paused ? "§e[左键] 暂停比赛" : "",
                        isLive &&  paused ? "§a[左键] 恢复比赛" : "",
                        "§c[右键] 强制关闭"));
        ctx.cardSlots.put(baseSlot, s.id());
        if (isLobby)           ctx.startSlots.put(baseSlot, s.id());
        else if (isLive && !paused) ctx.pauseSlots.put(baseSlot, s.id());
        else if (isLive)       ctx.resumeSlots.put(baseSlot, s.id());
        return card;
    }

    private static ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack is = new ItemStack(mat);
        ItemMeta meta = is.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            List<String> filtered = lore.stream().filter(l -> !l.isBlank()).toList();
            meta.setLore(filtered);
            is.setItemMeta(meta);
        }
        return is;
    }

    private static String stateLabel(RoomState s) {
        return switch (s) {
            case LOBBY    -> "§a大厅";
            case STARTING -> "§e准备中";
            case LIVE     -> "§c进行中";
            case ROUND_END-> "§6回合结束";
            case FINISHED -> "§7已结束";
            default       -> "§8关闭";
        };
    }

    public static final class Holder implements InventoryHolder {
        private final UUID playerId;
        private Inventory inventory;

        Holder(UUID playerId) { this.playerId = playerId; }
        UUID playerId() { return playerId; }
        void inventory(Inventory inventory) { this.inventory = inventory; }
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final class AdminContext {
        final Map<Integer, UUID> cardSlots   = new HashMap<>();
        final Map<Integer, UUID> startSlots  = new HashMap<>();
        final Map<Integer, UUID> pauseSlots  = new HashMap<>();
        final Map<Integer, UUID> resumeSlots = new HashMap<>();
        int reloadTutorialSlot = -1;
        int closeSlot          = -1;
    }
}
