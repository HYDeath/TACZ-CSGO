package cn.yaoguang.csgoarena.gui;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.Round;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.economy.MatchEconomy;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.csgoarena.service.TaczClientPresence;
import cn.yaoguang.csgoarena.tutorial.TutorialManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/**
 * Context-aware player hub GUI, opened via {@code /csgo gui}.
 *
 * <p>The layout adapts to the player's current situation:
 * <ul>
 *   <li><b>NO_ROOM</b> — browse and join LOBBY rooms + tutorial.</li>
 *   <li><b>LOBBY</b> — see current room roster, switch team, leave, start (host).</li>
 *   <li><b>MATCH_FREEZE</b> — open the buy menu, view balance/score, leave.</li>
 *   <li><b>MATCH_LIVE</b> — read-only status (score, balance, round) + leave.</li>
 * </ul>
 */
public final class PlayerGuiController implements Listener {

    private static final String GUI_TITLE = "§8[Arena] §f竞技大厅";
    private static final int    GUI_ROWS  = 3;  // 27 slots

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final TutorialManager tutorial;

    /** Tracks which player has which GUI open so we can handle clicks. */
    private final Map<UUID, GuiContext> open = new java.util.concurrent.ConcurrentHashMap<>();

    public PlayerGuiController(CsgoArenaPlugin plugin, RoomRegistry rooms,
                               TutorialManager tutorial) {
        this.plugin   = plugin;
        this.rooms    = rooms;
        this.tutorial = tutorial;
    }

    // ── Open (context dispatch) ────────────────────────────────────────────────

    public void open(Player player) {
        if (!TaczClientPresence.require(player)) return;
        var client = plugin.getArenaClientPort();
        if (client != null && client.hasMatchClient(player)) {
            client.openScreen(player, "lobby", "");
            return;
        }
        Holder holder = new Holder(player.getUniqueId());
        Inventory inv = Bukkit.createInventory(holder, GUI_ROWS * 9, GUI_TITLE);
        holder.inventory(inv);
        GuiContext ctx = new GuiContext();

        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) {
            renderNoRoom(player, inv, ctx);
        } else {
            RoundPhase phase = session.match()
                    .flatMap(Match::currentRound).map(Round::phase).orElse(null);
            if (session.state() == RoomState.LOBBY || session.state() == RoomState.STARTING) {
                renderLobby(player, session, inv, ctx);
            } else if (phase == RoundPhase.FREEZE) {
                renderMatchFreeze(player, session, inv, ctx);
            } else {
                renderMatchLive(player, session, inv, ctx);
            }
        }

        open.put(player.getUniqueId(), ctx);
        player.openInventory(inv);
    }

    // ── State: NO_ROOM — room browser ──────────────────────────────────────────

    private void renderNoRoom(Player player, Inventory inv, GuiContext ctx) {
        List<RoomSession> lobby = rooms.roomsInState(RoomState.LOBBY).stream()
                .filter(s -> s.ownerId().isPresent() || s.activeCount() > 0)
                .toList();
        if (lobby.isEmpty()) lobby = rooms.roomsInState(RoomState.LOBBY);
        int slot = 0;
        for (RoomSession s : lobby) {
            if (slot >= 18) break;
            int avail = s.def().maxPlayers() - s.activeCount();
            ItemStack item = item(Material.LIME_BED,
                    "§a" + s.def().id(),
                    List.of("§7玩家: §f" + s.activeCount() + "/" + s.def().maxPlayers(),
                            "§7地图: §f" + s.def().mapTemplateId(),
                            avail > 0 ? "§e点击加入" : "§c已满"));
            if (avail > 0) ctx.roomSlots.put(slot, s.id());
            inv.setItem(slot++, item);
        }
        if (lobby.isEmpty()) {
            inv.setItem(13, item(Material.BARRIER, "§c暂无可加入的房间",
                    List.of("§7请稍后再试，或联系管理员开房。")));
        }
        addTutorial(inv, ctx, 22);
    }

    // ── State: LOBBY — roster + team switch + leave (+ start for host) ─────────

    private void renderLobby(Player player, RoomSession s, Inventory inv, GuiContext ctx) {
        inv.setItem(4, item(Material.PAPER, "§b房间: §f" + s.def().id(),
                List.of("§7地图: §f" + s.def().mapTemplateId(),
                        "§7玩家: §f" + s.activeCount() + "/" + s.def().maxPlayers(),
                        "§7状态: " + stateLabel(s.state()))));

        Team myTeam = s.participant(player.getUniqueId())
                .map(RoomSession.Participant::team).orElse(null);

        long tCount  = countTeam(s, Team.T);
        long ctCount = countTeam(s, Team.CT);

        inv.setItem(11, item(Material.RED_WOOL,
                "§c潜伏者 §7— " + tCount,
                List.of(myTeam == Team.T ? "§a✔ 当前队伍" : "§e点击加入潜伏者")));
        ctx.joinTSlot = 11;

        inv.setItem(15, item(Material.BLUE_WOOL,
                "§9保卫者 §7— " + ctCount,
                List.of(myTeam == Team.CT ? "§a✔ 当前队伍" : "§e点击加入保卫者")));
        ctx.joinCtSlot = 15;

        // Host (first participant) may start the match once minimum players met
        boolean canStart = s.activeCount() >= s.def().minPlayers();
        inv.setItem(22, item(canStart ? Material.EMERALD_BLOCK : Material.GRAY_DYE,
                canStart ? "§a开始比赛" : "§7等待更多玩家",
                canStart ? List.of("§7玩家已就绪 — §e点击开始")
                         : List.of("§7需要至少 §f" + s.def().minPlayers() + " §7名玩家")));
        if (canStart) ctx.startSlot = 22;

        List<String> lore = new ArrayList<>();
        var different = s.def().rules().room().different(s.def().gameMode());
        if (different.isEmpty()) lore.add("§a全部按 CS2 规则");
        for (var rule : different) lore.add("§7" + rule.label() + ": §f" + rule.text(s.def().rules().value(rule)));
        lore.add("§e点击查看" + (s.isOwner(player.getUniqueId()) ? "和修改" : ""));
        inv.setItem(13, item(Material.WRITABLE_BOOK, "§b房间规则", lore));
        ctx.rulesSlot = 13;

        addLeave(inv, ctx, 26, s);
    }

    // ── State: MATCH_FREEZE — buy menu + status ────────────────────────────────

    private void renderMatchFreeze(Player player, RoomSession s, Inventory inv, GuiContext ctx) {
        renderScoreHeader(s, inv);
        renderBalance(player, s, inv, 4);

        inv.setItem(13, item(Material.EMERALD, "§a打开购买菜单",
                List.of("§7购买装备阶段可自由采购武器",
                        "§7余额: §a$" + balanceOf(player, s),
                        "§e点击打开商店")));
        ctx.buySlot = 13;

        addLeave(inv, ctx, 26, s);
    }

    // ── State: MATCH_LIVE — read-only status ───────────────────────────────────

    private void renderMatchLive(Player player, RoomSession s, Inventory inv, GuiContext ctx) {
        renderScoreHeader(s, inv);
        renderBalance(player, s, inv, 4);

        inv.setItem(13, item(Material.EMERALD, "§a打开购买菜单",
                List.of("§7购买装备阶段或购买区内可采购",
                        "§7余额: §a$" + balanceOf(player, s),
                        "§e离开购买区后无法成交")));
        ctx.buySlot = 13;

        addLeave(inv, ctx, 26, s);
    }

    // ── Shared widgets ─────────────────────────────────────────────────────────

    private void renderScoreHeader(RoomSession s, Inventory inv) {
        Match m = s.match().orElse(null);
        int t  = m == null ? 0 : m.sideScore(Team.T);
        int ct = m == null ? 0 : m.sideScore(Team.CT);
        int roundNo = s.match().flatMap(Match::currentRound).map(Round::number).orElse(0);
        inv.setItem(0, item(Material.PAPER,
                "§f第 §e" + roundNo + " §f回合",
                List.of("§c潜伏者 §f" + t + "  §7:  §f" + ct + " §9保卫者",
                        "§7地图: §f" + s.def().mapTemplateId())));
    }

    private void renderBalance(Player player, RoomSession s, Inventory inv, int slot) {
        inv.setItem(slot, item(Material.GOLD_INGOT, "§6账户余额",
                List.of("§a$" + balanceOf(player, s),
                        "§7局内经济，与背包货币独立")));
    }

    private int balanceOf(Player player, RoomSession s) {
        MatchEconomy eco = s.matchEconomy();
        return eco == null ? 0 : eco.balance(player.getUniqueId());
    }

    private void addTutorial(Inventory inv, GuiContext ctx, int slot) {
        inv.setItem(slot, item(Material.KNOWLEDGE_BOOK, "§e教程帮助",
                List.of("§7共 §f" + tutorial.playerPageCount() + " §7页",
                        "§e点击打开第一页")));
        ctx.tutorialSlot = slot;
    }

    private void addLeave(Inventory inv, GuiContext ctx, int slot, RoomSession s) {
        inv.setItem(slot, item(Material.RED_BED, "§c离开当前房间",
                List.of("§7房间: §f" + s.def().id(),
                        "§7状态: " + stateLabel(s.state()),
                        "§c点击离开")));
        ctx.leaveSlot = slot;
    }

    // ── Click handler ────────────────────────────────────────────────────────

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)
                || !holder.playerId().equals(player.getUniqueId())) return;
        event.setCancelled(true);
        GuiContext ctx = open.get(player.getUniqueId());
        if (ctx == null) return;
        int slot = event.getRawSlot();

        if (slot == ctx.tutorialSlot) {
            player.closeInventory();
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t ->
                    sendTutorialPage(player, 1));
            return;
        }
        if (slot == ctx.rulesSlot) {
            plugin.getRoomRulesGui().open(player);
            return;
        }
        if (slot == ctx.leaveSlot) {
            player.closeInventory();
            plugin.getArenaListener().leaveRoom(player);
            return;
        }
        if (slot == ctx.buySlot) {
            player.closeInventory();
            var buy = plugin.getBuyMenuGui();
            if (buy != null) {
                player.getScheduler().run(plugin, t -> buy.open(player), null);
            } else {
                player.sendMessage("§c[Arena] 购买菜单尚未就绪（TACZ Bridge 未加载）。");
            }
            return;
        }
        if (slot == ctx.startSlot) {
            player.closeInventory();
            rooms.findByPlayer(player.getUniqueId()).ifPresent(s ->
                    plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                        s.setReady(player.getUniqueId(), true);
                        String reason = plugin.getCoordinator().startMatchReason(s.id());
                        if (reason != null) player.sendMessage("§c[Arena] " + reason);
                    }));
            return;
        }
        if (slot == ctx.joinTSlot || slot == ctx.joinCtSlot) {
            Team team = (slot == ctx.joinTSlot) ? Team.T : Team.CT;
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                plugin.getArenaListener().switchTeam(player, team);
                // Reopen to reflect the new team selection
                player.getScheduler().runDelayed(plugin, t2 -> open(player), null, 2L);
            });
            return;
        }
        UUID roomId = ctx.roomSlots.get(slot);
        if (roomId != null) {
            player.closeInventory();
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t ->
                    plugin.getArenaListener().joinRoom(player, roomId, Team.CT));
        }
    }

    @EventHandler
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player
                && event.getView().getTopInventory().getHolder() instanceof Holder)
            open.remove(player.getUniqueId());
    }

    // ── Tutorial page ────────────────────────────────────────────────────────

    public void sendTutorialPage(Player player, int page) {
        tutorial.playerPage(page).ifPresentOrElse(p -> {
            player.sendMessage("§8§m                                        §r");
            player.sendMessage(" §e" + p.title()
                    + " §8[§7" + page + "/" + tutorial.playerPageCount() + "§8]");
            player.sendMessage("§8§m                                        §r");
            p.lines().forEach(player::sendMessage);
            player.sendMessage("§8§m                                        §r");
            if (page < tutorial.playerPageCount())
                player.sendMessage("§7下一页: §e/csgo help " + (page + 1));
        }, () -> player.sendMessage("§c[Arena] 没有第 " + page + " 页。"));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static long countTeam(RoomSession s, Team team) {
        return s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() == team).count();
    }

    private static ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack is = new ItemStack(mat);
        ItemMeta meta = is.getItemMeta();
        if (meta != null) { meta.setDisplayName(name); meta.setLore(lore); is.setItemMeta(meta); }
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

    private static final class GuiContext {
        final Map<Integer, UUID> roomSlots = new HashMap<>();
        int tutorialSlot = -1;
        int leaveSlot    = -1;
        int rulesSlot    = -1;
        int buySlot      = -1;
        int startSlot    = -1;
        int joinTSlot    = -1;
        int joinCtSlot   = -1;
    }
}
