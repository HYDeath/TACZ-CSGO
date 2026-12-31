package cn.yaoguang.csgoarena.gui;

import cn.yaoguang.csgoarena.ArenaPermissions;
import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.RoomRules;
import cn.yaoguang.csgoarena.domain.RoomView;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomRulesService;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * The rules of a room: a screen of the mod, or a chest with one item per rule for clients without that screen.
 * Everybody in the room can look, its owner can change them before the match. Admins open the same for what a
 * map asks for.
 */
public final class RoomRulesGui implements Listener {
    private static final int RULE_SLOTS = 45;
    private static final int BACK = 45;
    private static final int MID_JOIN = 47;
    private static final int SUMMARY = 49;
    private static final int RESET_ALL = 53;

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final RoomRulesService service;
    /** Who has the rules open in a screen of the mod instead of the chest. */
    private final Map<UUID, Holder> screens = new ConcurrentHashMap<>();
    /** The room every client knows its player to be in. Somebody who comes back is another player, and knows of none. */
    private final Map<Player, UUID> known = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public RoomRulesGui(CsgoArenaPlugin plugin, RoomRegistry rooms, RoomRulesService service) {
        this.plugin = plugin;
        this.rooms = rooms;
        this.service = service;
    }

    /** Must run on the player's thread. */
    public void open(Player player) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) {
            player.sendMessage("§c[Arena] 你不在房间中。");
            return;
        }
        show(player, new Holder(session, null, session.def()));
    }

    /** What rooms on this map start with; only for admins. */
    public void openMap(Player admin, RoomDefinition map) {
        show(admin, new Holder(null, map, map));
    }

    private void show(Player player, Holder holder) {
        var client = plugin.getArenaClientPort();
        // Asked for twice, for example by a double click: it is the same screen, with what was changed in it.
        Holder shown = screens.get(player.getUniqueId());
        if (shown != null && shown.scope().equals(holder.scope())) holder = shown;
        if (client != null && client.sendRoom(player, view(player, holder), true)) {
            shown = screens.put(player.getUniqueId(), holder);
            if (shown != null && shown != holder) finish(player, shown);
            return;
        }
        holder.inventory = Bukkit.createInventory(holder, 54,
                holder.map == null ? "§8房间规则" : "§8地图规则 " + holder.map.id());
        render(player, holder);
        player.openInventory(holder.inventory);
    }

    // ── The screen of the mod ──

    private RoomView view(Player player, Holder holder) {
        RoomDefinition definition = holder.definition();
        RoomSession session = holder.session;
        String refusal = holder.map != null ? null : RoomRulesService.refusal(session, player.getUniqueId(), ArenaPermissions.isAdmin(player));
        String note = holder.map != null ? "以后在这张地图上开的房间都从这些规则开始"
                : refusal != null ? refusal
                : definition.stakeAmount() <= 0 && !service.paysOfficialReward(session) ? "改过规则的房间没有官方奖励" : "";
        List<RoomView.Rule> rules = holder.rules().stream().map(rule -> new RoomView.Rule(rule, rule.standard(definition.gameMode()),
                definition.rules().value(rule), definition.rules().room().own(rule).isPresent())).toList();
        var stakes = plugin.getStakeEscrows();
        List<RoomView.Member> members = session == null ? List.of() : session.participants().values().stream()
                .map(member -> {
                    Player online = plugin.getServer().getPlayer(member.playerId());
                    String name = online != null ? online.getName() : plugin.getServer().getOfflinePlayer(member.playerId()).getName();
                    return new RoomView.Member(member.playerId(), name == null ? "?" : name, member.team(),
                            session.isReady(member.playerId()), session.isOwner(member.playerId()), online != null,
                            stakes != null && stakes.confirmed(session, member.playerId()));
                })
                .sorted(java.util.Comparator.comparing(RoomView.Member::name, String.CASE_INSENSITIVE_ORDER)).toList();
        return new RoomView(holder.scope(), holder.map != null ? holder.map.id() : definition.displayName(), definition.gameMode(), note,
                refusal == null, definition.allowMidJoin(), definition.stakeAmount() > 0, members, rules);
    }

    /** The room this player is in, for the lobby screen, or that they are in none. */
    public void sendRoom(Player player) {
        var client = plugin.getArenaClientPort();
        Holder screen = screens.get(player.getUniqueId());
        // The client shows one room or map at a time.
        if (client == null || screen != null && screen.map != null) return;
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        boolean told = client.sendRoom(player, session == null ? RoomView.NONE : view(player, new Holder(session, null, session.def())), false);
        // A client that has only just come does not listen yet: it is told in the next second.
        if (session == null || !told) known.remove(player);
        else known.put(player, session.id());
    }

    /** With the end of a match the client forgets its room as well. */
    public void forgotten(Player player) { known.remove(player); }

    /** Once a second: however somebody came into a room or out of it, their client knows. In a room the key of the lobby is ours. */
    public void tellNews() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
            if (isNews(known.get(player), session == null ? null : session.id(), session != null && session.state() == cn.yaoguang.csgoarena.domain.RoomState.LOBBY)) sendRoom(player);
        }
    }

    static boolean isNews(UUID known, UUID room, boolean waits) { return known == null ? room != null && waits : !known.equals(room); }

    /**
     * Somebody came, left, changed the team or got ready: this player sees it at once, the others with
     * the next news of the room.
     */
    public void membersChanged(Player player) {
        sendRoom(player);
        rooms.findByPlayer(player.getUniqueId()).ifPresent(this::refreshViewers);
    }

    public void membersChanged(RoomSession session) { refreshViewers(session); }

    /**
     * A request of the rules screen. Nothing in it is trusted: the player must have that room or map open,
     * and the value goes through the same checks as a click in the chest.
     *
     * @param scope what the screen showed; a request for another room than the open one is dropped
     */
    public void request(Player player, String action, String scope, String key, String value) {
        Holder holder = screens.get(player.getUniqueId());
        if (holder == null || !holder.scope().equals(scope)) return;
        switch (action) {
            case "rules_close" -> {
                if (screens.remove(player.getUniqueId(), holder)) finish(player, holder);
                // Their client has the map now instead of the room they may be in.
                if (holder.map != null) forgotten(player);
            }
            case "rules_reset_all" -> change(player, holder, before -> before.withRules(before.rules().withRoom(holder.map != null ? RoomRules.CS2 : holder.session.mapRules())));
            case "rule_midjoin" -> {
                if (holder.map == null) change(player, holder, before -> before.withMidJoin("1".equals(value)));
            }
            case "rule_set", "rule_reset" -> {
                RoomRule rule = RoomRule.byKey(key).filter(holder.rules()::contains).orElse(null);
                if (rule == null) return;
                if (action.equals("rule_reset")) {
                    change(player, holder, before -> reset(holder, before, rule));
                    return;
                }
                int wanted;
                try {
                    wanted = Integer.parseInt(value);
                } catch (NumberFormatException malformed) {
                    return;
                }
                change(player, holder, before -> before.withRules(before.rules().withRoom(before.rules().room().with(rule, rule.clamp(wanted)))));
            }
            default -> { }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Holder holder = screens.remove(event.getPlayer().getUniqueId());
        if (holder != null) finish(event.getPlayer(), holder);
    }

    private void refresh(Player player, Holder holder) {
        var client = plugin.getArenaClientPort();
        if (client != null) client.sendRoom(player, view(player, holder), false);
    }

    /** Tells somebody who enters a room what is different in it. */
    public void tellDifferences(Player player, RoomSession session) {
        String text = differences(session.def().rules().room(), session.def().gameMode());
        if (text.isEmpty()) return;
        player.sendMessage("§e[Arena] 本房间有规则和 CS2 不同：§f" + text);
        player.sendMessage("§7输入 §f/csgo rules §7查看全部规则。");
    }

    static String differences(RoomRules rules, RoomDefinition.GameMode mode) {
        return rules.different(mode).stream()
                .map(rule -> rule.label() + " " + rule.text(rules.value(rule, mode)))
                .collect(Collectors.joining("§7、§f"));
    }

    /** What changed from one to the other, or an empty text. */
    static String changes(RoomDefinition before, RoomDefinition after) {
        List<String> changed = new ArrayList<>();
        for (RoomRule rule : RoomRule.of(after.gameMode())) {
            int old = before.rules().value(rule);
            int now = after.rules().value(rule);
            if (old != now) changed.add(rule.label() + " " + rule.text(old) + " → " + rule.text(now));
        }
        if (before.allowMidJoin() != after.allowMidJoin()) {
            changed.add("中途加入 " + (after.allowMidJoin() ? "开" : "关"));
        }
        return String.join("§7、§f", changed);
    }

    /** The value one click leads to. Choices go round, numbers stop at their limits. */
    static int next(RoomRule rule, int value, boolean up, boolean fast) {
        int step = up ? rule.step() : -rule.step();
        if (rule.unit() == RoomRule.Unit.CHOICE || rule.unit() == RoomRule.Unit.SWITCH) {
            int count = rule.max() - rule.min() + 1;
            return rule.min() + Math.floorMod(rule.clamp(value) - rule.min() + step, count);
        }
        return rule.clamp(value + (fast ? 10 * step : step));
    }

    private void render(Player player, Holder holder) {
        RoomDefinition definition = holder.definition();
        String refusal = holder.map != null ? null : RoomRulesService.refusal(
                holder.session, player.getUniqueId(), ArenaPermissions.isAdmin(player));
        Inventory inventory = holder.inventory;
        inventory.clear();
        List<RoomRule> rules = holder.rules();
        for (int i = 0; i < rules.size(); i++) inventory.setItem(i, ruleItem(rules.get(i), definition, refusal == null));
        if (holder.map == null) {
            inventory.setItem(BACK, item(Material.ARROW, "§f返回房间", List.of()));
            boolean staked = definition.stakeAmount() > 0;
            List<String> lore = new ArrayList<>(List.of("§7现在: §f" + (definition.allowMidJoin() ? "开" : "关")));
            if (staked) lore.add("§7押注房间不能中途加入");
            else if (refusal == null) lore.add("§e点击切换");
            inventory.setItem(MID_JOIN, item(Material.OAK_DOOR, "§e比赛中途加入", lore));
        }
        inventory.setItem(SUMMARY, summary(holder, definition, refusal));
        if (refusal == null) {
            inventory.setItem(RESET_ALL, item(Material.BARRIER, "§c全部恢复默认",
                    List.of(holder.map != null ? "§7所有规则都按 CS2 来" : "§7回到这张地图的默认规则", "§e按住 Shift 点击")));
        }
    }

    private ItemStack summary(Holder holder, RoomDefinition definition, String refusal) {
        List<String> lore = new ArrayList<>();
        List<RoomRule> different = definition.rules().room().different(definition.gameMode());
        if (different.isEmpty()) lore.add("§a全部按 CS2 规则");
        for (RoomRule rule : different) {
            lore.add("§7" + rule.label() + ": §f" + rule.text(definition.rules().value(rule))
                    + " §8(CS2 " + rule.text(rule.standard(definition.gameMode())) + ")");
        }
        if (holder.map != null) {
            lore.add("§7以后在这张地图上开的房间都从这些规则开始");
        } else {
            if (definition.stakeAmount() <= 0 && !service.paysOfficialReward(holder.session)) lore.add("§6改过规则的房间没有官方奖励");
            if (refusal != null) lore.add("§8" + refusal);
        }
        return item(Material.WRITTEN_BOOK, "§b和 CS2 不同的规则: §f" + different.size(), lore);
    }

    private static ItemStack ruleItem(RoomRule rule, RoomDefinition definition, boolean editable) {
        int value = definition.rules().value(rule);
        int standard = rule.standard(definition.gameMode());
        boolean own = definition.rules().room().own(rule).isPresent();
        List<String> lore = new ArrayList<>();
        lore.add("§7现在: §f" + rule.text(value) + (own || value == standard ? "" : " §8(服务器配置)"));
        lore.add("§7CS2: §f" + rule.text(standard));
        if (editable) {
            boolean choice = rule.unit() == RoomRule.Unit.CHOICE || rule.unit() == RoomRule.Unit.SWITCH;
            lore.add(choice ? "§e点击切换" : "§e左键增加，右键减少，按住 Shift 一次十格");
            if (own) lore.add("§e按 Q 恢复默认");
        }
        ItemStack stack = item(icon(rule), (value == standard ? "§f" : "§6") + rule.label() + ": " + rule.text(value), lore);
        if (value != standard) stack.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return stack;
    }

    private static Material icon(RoomRule rule) {
        return switch (rule) {
            case ROUNDS_TO_WIN, KILLS_TO_WIN -> Material.GOLDEN_HELMET;
            case FREEZE_TIME -> Material.PACKED_ICE;
            case ROUND_TIME, BUY_TIME, ROUND_END_TIME -> Material.CLOCK;
            case PLANT_TIME, BOMB_TIME -> Material.TNT;
            case DEFUSE_TIME, DEFUSE_KIT_TIME -> Material.SHEARS;
            case C4_BLAST, C4_RANGE -> Material.FIRE_CHARGE;
            case HALF_TIME -> Material.COMPASS;
            case HALF_BREAK -> Material.CAKE;
            case TIMEOUTS -> Material.BELL;
            case TIMEOUT_TIME -> Material.CANDLE;
            case SURRENDER -> Material.WHITE_BANNER;
            case KILLER_VIEW -> Material.ENDER_EYE;
            case RADAR -> Material.FILLED_MAP;
            case TEAM_NAMES -> Material.NAME_TAG;
            case HIT_MARKER -> Material.TARGET;
            case OVERTIME -> Material.EXPERIENCE_BOTTLE;
            case START_MONEY, OVERTIME_MONEY, MAX_MONEY -> Material.EMERALD;
            case WEAPONS -> Material.IRON_SWORD;
            case DEATH_GRENADES -> Material.SNOWBALL;
            case START_HEALTH -> Material.GOLDEN_APPLE;
            case START_ARMOR -> Material.IRON_CHESTPLATE;
            case FALL_DAMAGE -> Material.FEATHER;
            case RUN_SPEED -> Material.LEATHER_BOOTS;
            case FRIENDLY_FIRE_GUNS, FRIENDLY_FIRE_OTHER, FRIENDLY_FIRE_GRENADES, SELF_DAMAGE -> Material.RED_DYE;
            case IDLE_KICK -> Material.CLOCK;
            case TEAM_DAMAGE_KICK -> Material.IRON_BARS;
            case VOTE_KICK -> Material.PAPER;
            case WARMUP -> Material.CAMPFIRE;
            case SPECTATE -> Material.ENDER_EYE;
            case BARRIERS -> Material.BARRIER;
            case DOORS -> Material.OAK_DOOR;
        };
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        int slot = event.getRawSlot();
        ClickType click = event.getClick();
        // The client sends it on top of the two clicks it is made of.
        if (click == ClickType.DOUBLE_CLICK) return;
        if (slot == BACK && holder.map == null) {
            boolean screen = plugin.getArenaClientPort() != null && plugin.getArenaClientPort().hasMatchClient(player);
            player.getScheduler().run(plugin, task -> {
                // A screen of the mod does not close the chest by itself, and that is what ends the change of the rules.
                if (screen) player.closeInventory();
                plugin.getPlayerGui().open(player);
            }, null);
        } else if (slot == MID_JOIN && holder.map == null) {
            change(player, holder, before -> before.withMidJoin(!before.allowMidJoin()));
        } else if (slot == RESET_ALL && click.isShiftClick()) {
            change(player, holder, before -> before.withRules(before.rules().withRoom(holder.map != null ? RoomRules.CS2 : holder.session.mapRules())));
        } else if (slot >= 0 && slot < Math.min(RULE_SLOTS, holder.rules().size())) {
            RoomRule rule = holder.rules().get(slot);
            if (click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
                change(player, holder, before -> reset(holder, before, rule));
            } else if (click.isLeftClick() || click.isRightClick()) {
                boolean up = click.isLeftClick();
                boolean fast = click.isShiftClick();
                change(player, holder, before -> before.withRules(before.rules().withRoom(before.rules().room()
                        .with(rule, next(rule, before.rules().value(rule), up, fast)))));
            }
        }
    }

    /** Back to what the admin has set for this map, with which the room began; from there to CS2. */
    private static RoomDefinition reset(Holder holder, RoomDefinition before, RoomRule rule) {
        RoomRules now = before.rules().room();
        now = holder.map == null ? now.reset(rule, holder.session.mapRules(), before.gameMode()) : now.without(rule);
        return before.withRules(before.rules().withRoom(now));
    }

    private void change(Player player, Holder holder, UnaryOperator<RoomDefinition> edit) {
        boolean admin = ArenaPermissions.isAdmin(player);
        if (holder.map != null) {
            if (!admin) return;
            holder.map = edit.apply(holder.map);
            if (holder.inventory == null) refresh(player, holder);
            else render(player, holder);
            return;
        }
        // Rooms change on one thread only, the same one that starts matches.
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            RoomDefinition before = holder.session.def();
            String refusal = rooms.findByPlayer(player.getUniqueId()).orElse(null) != holder.session
                    ? "你不在这个房间中" : service.change(player.getUniqueId(), admin, edit);
            if (refusal != null) {
                // The chat is behind the screen.
                if (holder.inventory == null) plugin.getArenaClientPort().sendSnapshot(player, "lobby", "rgb:E56B6B:FB7299:" + refusal);
                else player.sendMessage("§c[Arena] " + refusal);
            }
            if (!holder.session.def().equals(before)) refreshViewers(holder.session);
            else if (holder.inventory == null) refresh(player, holder); // takes back what the screen shows already
        });
    }

    /** Rooms whose members will be told in a moment, however often something changes until then. */
    private final java.util.Set<UUID> news = ConcurrentHashMap.newKeySet();

    /** Everybody who is looking at the rules or members of this room sees the new ones. */
    private void refreshViewers(RoomSession session) {
        if (!news.add(session.id())) return;
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
            news.remove(session.id());
            tellViewers(session);
        }, 2L);
    }

    private void tellViewers(RoomSession session) {
        session.participants().keySet().forEach(id -> {
            Player viewer = plugin.getServer().getPlayer(id);
            if (viewer == null) return;
            // The lobby screen shows the members and what is different, so every client with it gets the news.
            Holder screen = screens.get(id);
            if (screen != null && screen.session == session) refresh(viewer, screen);
            else sendRoom(viewer);
            viewer.getScheduler().run(plugin, task -> {
                if (viewer.getOpenInventory().getTopInventory().getHolder() instanceof Holder open
                        && open.session == session) render(viewer, open);
            }, null);
        });
    }

    /** One message for everything that was changed, not one per click. */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)
                || !(event.getPlayer() instanceof Player player)) return;
        finish(player, holder);
    }

    private void finish(Player player, Holder holder) {
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
            if (holder.map != null) {
                if (holder.map.rules().equals(holder.opened.rules())) return;
                String changes = changes(holder.opened, holder.map);
                player.sendMessage(plugin.saveMapRules(holder.map)
                        ? "§a[Arena] 已保存地图规则：§f" + (changes.isEmpty() ? "恢复默认" : changes)
                        : "§c[Arena] 保存失败，地图已不存在。");
                return;
            }
            // A guest who closes the chest does not end the change of the owner.
            if (holder.session.ownerId().isEmpty() || holder.session.isOwner(player.getUniqueId())) {
                tell(holder.session, player.getName());
            }
        });
    }

    /** Tells everybody in the room what was changed since they were last told. On the global region thread. */
    public void tell(RoomSession session, String by) {
        service.told(session).ifPresent(known -> {
            String changes = changes(known, session.def());
            String text = changes.isEmpty() ? "§e[Arena] " + by + " 看过房间规则，没有改动。请重新准备。"
                    : "§e[Arena] " + by + " 改了房间规则：§f" + changes + "§e。请重新准备。输入 §f/csgo rules §e查看。";
            session.participants().keySet().forEach(id -> {
                Player member = plugin.getServer().getPlayer(id);
                if (member != null) member.sendMessage(text);
            });
        });
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(meta -> {
            meta.setDisplayName(name);
            meta.setLore(lore);
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
        });
        return stack;
    }

    private static final class Holder implements InventoryHolder {
        /** The room, or null when an admin edits a map. */
        private final RoomSession session;
        private final RoomDefinition opened;
        private volatile RoomDefinition map;
        private Inventory inventory;

        private Holder(RoomSession session, RoomDefinition map, RoomDefinition opened) {
            this.session = session;
            this.map = map;
            this.opened = opened;
        }

        private String scope() { return map != null ? "map:" + map.id() : session.id().toString(); }

        private RoomDefinition definition() { return map != null ? map : session.def(); }

        /** A room never takes the number of wins from its map, and never changes how the map is built. */
        private List<RoomRule> rules() {
            return RoomRule.of(definition().gameMode()).stream().filter(rule -> map == null ? !rule.ofMap()
                    : rule != RoomRule.ROUNDS_TO_WIN && rule != RoomRule.KILLS_TO_WIN).toList();
        }

        @Override public Inventory getInventory() { return inventory; }
    }
}
