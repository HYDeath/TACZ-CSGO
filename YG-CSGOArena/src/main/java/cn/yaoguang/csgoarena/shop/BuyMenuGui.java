package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.economy.MatchEconomy;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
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
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * CS:GO-style weapon buy menu — a 6-row chest opened only during the FREEZE phase.
 */
public final class BuyMenuGui implements Listener {

    private static final WeaponCategory[] TABS = WeaponCategory.values();
    private static final int  TAB_ROW_END = 8;
    private static final int  CONTENT_START = 9;
    private static final int  ROWS = 6;

    private final Plugin         plugin;
    private final RoomRegistry   rooms;
    private final WeaponShop     shop;

    // Touched from every player's entity thread (Folia), so these must be concurrent.
    private final Map<UUID, GuiState> open = new java.util.concurrent.ConcurrentHashMap<>();
    private final Set<UUID> switching = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static final class GuiState {
        WeaponCategory tab = WeaponCategory.PISTOL;
    }

    public static final class Holder implements InventoryHolder {
        private final UUID playerId;
        private Inventory inventory;

        Holder(UUID playerId) { this.playerId = playerId; }

        UUID playerId() { return playerId; }

        void inventory(Inventory inventory) { this.inventory = inventory; }

        @Override
        public Inventory getInventory() { return inventory; }
    }

    public BuyMenuGui(Plugin plugin, RoomRegistry rooms, WeaponShop shop, WeaponGiverPort giver) {
        this.plugin = plugin;
        this.rooms  = rooms;
        this.shop   = shop;
    }

    private boolean shopOpenFor(Player player) {
        if (plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                && arena.getArenaBuyService() != null) {
            return arena.getArenaBuyService().canBrowse(player);
        }
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        return session != null && session.match()
                .flatMap(m -> m.currentRound())
                .filter(r -> ArenaBuyService.isShopPhase(r.phase(), session.def().gameMode()))
                .isPresent();
    }

    public void open(Player player) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) {
            player.sendMessage("§c[商店] 只有加入战局后才能购买。");
            return;
        }

        if (!shopOpenFor(player)) {
            player.sendMessage("§c[商店] 只能在购买阶段购买武器！");
            return;
        }

        Team team = getTeam(session, player);
        if (team == null || team == Team.SPECTATOR) return;
        if (plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena && arena.getArenaClientPort() != null
                && arena.getArenaClientPort().hasMatchClient(player)) {
            arena.getArenaClientPort().openScreen(player, "buy", "");
            return;
        }

        GuiState state = open.computeIfAbsent(player.getUniqueId(), k -> new GuiState());
        render(player, session, team, state);
    }

    public void closeForRoom(RoomSession session) {
        if (session == null) return;
        for (UUID id : List.copyOf(open.keySet())) {
            if (session.participant(id).isEmpty()) continue;
            open.remove(id);
            switching.remove(id);
            Player player = plugin.getServer().getPlayer(id);
            if (player != null) {
                player.getScheduler().run(plugin, task -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() instanceof Holder) {
                        player.closeInventory();
                    }
                }, null);
            }
        }
    }

    public void refreshOpenTitles(RoomSession session, int freezeSecondsLeft) {
        if (session == null) return;
        for (UUID id : List.copyOf(open.keySet())) {
            if (session.participant(id).isEmpty()) continue;
            Player player = plugin.getServer().getPlayer(id);
            if (player == null || !player.isOnline()) continue;
            GuiState state = open.get(id);
            if (state == null) continue;
            MatchEconomy economy = session.matchEconomy();
            int balance = economy == null ? 0 : economy.balance(id);
            String nextTitle = title(balance, state.tab, freezeSecondsLeft);
            player.getScheduler().run(plugin, task -> {
                if (!player.isOnline()) return;
                if (!(player.getOpenInventory().getTopInventory().getHolder() instanceof Holder holder)) return;
                if (!holder.playerId().equals(player.getUniqueId())) return;
                player.getOpenInventory().setTitle(nextTitle);
            }, null);
        }
    }

    private int freezeSeconds(RoomSession session) {
        if (!(plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena) || session == null) return 0;
        return arena.getCoordinator() == null ? 0 : arena.getCoordinator().freezeSecondsLeft(session.id());
    }

    static String title(int balance, WeaponCategory tab, int freezeSeconds) {
        return BuyMenuTitle.of(balance, tab, freezeSeconds);
    }

    private void render(Player player, RoomSession session, Team team, GuiState state) {
        MatchEconomy economy = session.matchEconomy();
        int balance = economy == null ? 0 : economy.balance(player.getUniqueId());

        Holder holder = new Holder(player.getUniqueId());
        Inventory inv = Bukkit.createInventory(holder, ROWS * 9, title(balance, state.tab, freezeSeconds(session)));
        holder.inventory(inv);

        for (int i = 0; i < TABS.length && i < TAB_ROW_END; i++) {
            WeaponCategory cat = TABS[i];
            boolean active = cat == state.tab;
            Material mat = tabMaterial(cat);
            String name = (active ? "§f§l" : "§7") + cat.displayName();
            List<String> lore = active
                    ? List.of("§e▶ 当前分类", cat.description())
                    : List.of(cat.description(), "§e点击切换");
            inv.setItem(i, item(mat, name, lore));
        }
        inv.setItem(8, item(Material.EMERALD,
                "§a余额: §e$" + balance,
                List.of("§7最大资金: §f$" + (economy == null ? 16000 : economy.maxBalance()),
                        "§7同槽武器会替换当前装备",
                        "§7刀具免费",
                        "§e冻结阶段结束后商店关闭")));

        List<ShopEntry> entries = shop.forTeam(state.tab, team, session.def().rules());
        for (int i = 0; i < entries.size() && i < 45; i++) {
            ShopEntry e = entries.get(i);
            boolean canAfford = balance >= e.price();
            boolean restricted = !e.availableFor(team);
            String nameColor = e.category() == WeaponCategory.KNIFE ? "§f" : (canAfford ? "§f" : "§7");
            inv.setItem(CONTENT_START + i, item(entryMaterial(state.tab, canAfford || e.price() == 0),
                    nameColor + e.displayName(),
                    withRefund(buildEntryLore(e, balance, canAfford, restricted), player, e)));
        }

        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        if (!holder.playerId().equals(player.getUniqueId())) return;

        event.setCancelled(true);
        GuiState state = open.computeIfAbsent(player.getUniqueId(), k -> new GuiState());

        int slot = event.getRawSlot();
        if (slot < 0 || slot >= ROWS * 9) return;

        if (slot < TAB_ROW_END) {
            state.tab = TABS[slot];
            RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
            if (session == null) return;
            Team team = getTeam(session, player);
            if (team == null) return;
            switching.add(player.getUniqueId());
            GuiState tabState = state;
            // openInventory must run on the player's own thread, not the global region.
            player.getScheduler().run(plugin, t -> render(player, session, team, tabState),
                    () -> switching.remove(player.getUniqueId()));
            return;
        }
        if (slot == 8) return;

        if (slot >= CONTENT_START) {
            int idx = slot - CONTENT_START;
            RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
            if (session == null) return;

            if (!shopOpenFor(player)) {
                player.sendMessage("§c[商店] 购买时间已结束，无法购买！");
                player.closeInventory();
                open.remove(player.getUniqueId());
                return;
            }

            Team team = getTeam(session, player);
            if (team == null) return;

            List<ShopEntry> entries = shop.forTeam(state.tab, team, session.def().rules());
            if (idx >= entries.size()) return;

            ShopEntry entry = entries.get(idx);
            var round = ArenaBuyService.buyRound(session).orElse(null);
            if (round == null) return;
            var service = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                    ? arena.getArenaBuyService() : null;
            if (service == null) {
                player.sendMessage("§c[商店] 购买服务尚未就绪。");
                return;
            }
            if (event.isRightClick()) {
                BuyResult back = service.sell(player, entry.gunId());
                player.sendMessage(back.success()
                        ? "§a[商店] 已退回 §f" + entry.displayName() + " §a(§e+$" + back.refunded() + "§a) → 余额 §e$" + back.balance()
                        : "§c[商店] 不能退货：只能退本回合买的、没用过的装备。");
                if (back.success()) {
                    switching.add(player.getUniqueId());
                    player.getScheduler().run(plugin, t -> render(player, session, team, state),
                            () -> switching.remove(player.getUniqueId()));
                }
                return;
            }
            service.whenEquipped(player, () -> {
                BuyResult result = service.buy(player, round.id(), entry.gunId(), 1, UUID.randomUUID());
                if (!result.success()) {
                    player.sendMessage("§c[商店] 购买失败: §f" + failureText(result.failure()));
                    return;
                }

                int newBal = result.balance();
                if (entry.category() == WeaponCategory.KNIFE) {
                    player.sendMessage("§a[商店] 已换成 §f" + entry.displayName() + " §7(免费)");
                } else {
                    player.sendMessage("§a[商店] 已购买 §f" + entry.displayName()
                            + " §a(§e-$" + result.charged() + "§a) → 余额 §e$" + newBal);
                }
                if (open.get(player.getUniqueId()) != state) return; // closed while it waited

                switching.add(player.getUniqueId());
                player.getScheduler().run(plugin, t -> render(player, session, team, state),
                        () -> switching.remove(player.getUniqueId()));
            });
        }
    }

    @EventHandler
    public void onInventoryClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player p)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder)) return;
        if (switching.remove(p.getUniqueId())) return;
        open.remove(p.getUniqueId());
    }

    private static String failureText(BuyFailureCode code) {
        return switch (code) {
            case NOT_IN_ARENA, NOT_PARTICIPANT -> "未在战局中";
            case NOT_FREEZE, ROUND_ENDED -> "不在购买时间";
            case NOT_IN_BUYZONE -> "不在购买区";
            case NOT_ALIVE -> "已阵亡";
            case TEAM_RESTRICTED -> "阵营限制";
            case INSUFFICIENT_FUNDS -> "资金不足";
            case ALREADY_OWNED -> "已拥有该装备";
            case CATEGORY_LIMIT -> "本回合已达上限";
            case DELIVERY_FAILED -> "发放失败";
            default -> code.name();
        };
    }

    private List<String> withRefund(List<String> lore, Player player, ShopEntry entry) {
        var service = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena ? arena.getArenaBuyService() : null;
        int refund = service == null ? -1 : service.refundFor(player, entry.gunId());
        if (refund > 0) lore.add("§e右键退货 §7(§e+$" + refund + "§7)");
        return lore;
    }

    private static Team getTeam(RoomSession session, Player player) {
        var p = session.participants().get(player.getUniqueId());
        return p == null ? null : p.team();
    }

    private static List<String> buildEntryLore(ShopEntry e, int balance, boolean canAfford, boolean restricted) {
        List<String> lore = new ArrayList<>();
        if (e.category() == WeaponCategory.KNIFE) {
            lore.add("§a免费");
            lore.add("§7购买后替换当前小刀");
        } else {
            lore.add("§7价格: " + (canAfford ? "§e" : "§c") + "$" + e.price());
            LoadoutSlot slot = e.slot();
            if (slot.replacesOnBuy() && slot != LoadoutSlot.MELEE) {
                String series = slot == LoadoutSlot.SECONDARY ? "副武器"
                        : slot == LoadoutSlot.GRENADE ? "投掷物" : "主武器";
                lore.add("§7购买后把身上的" + series + "掉到脚下并手持新的");
            }
            if (slot == LoadoutSlot.GRENADE) {
                int carry = GrenadeKind.of(e.gunId()).maxCarry();
                if (carry > 0) {
                    lore.add("§7最多携带 " + carry + " 颗，投掷物合计 " + GrenadeKind.MAX_CARRIED_TOTAL + " 颗");
                }
            } else if (ArenaArmorItems.HELMET_TOKEN.equals(e.gunId())) {
                lore.add("§7已有满值护甲时只收头盔的差价");
            } else if (ArenaArmorItems.VEST_TOKEN.equals(e.gunId())) {
                lore.add("§7护甲值被打掉后可以重新购买");
            }
        }
        if (e.teamOnly() != null) {
            lore.add("§7专属: " + (e.teamOnly() == Team.T ? "§c潜伏者" : "§9保卫者"));
        }
        lore.add("");
        if (restricted) {
            lore.add("§c✗ 阵营限制");
        } else if (e.category() != WeaponCategory.KNIFE && !canAfford) {
            lore.add("§c✗ 资金不足 (差 §e$" + (e.price() - balance) + "§c)");
        } else {
            lore.add(e.category() == WeaponCategory.KNIFE ? "§a✔ 点击更换" : "§a✔ 点击购买");
        }
        return lore;
    }

    private static Material tabMaterial(WeaponCategory cat) {
        return switch (cat) {
            case PISTOL  -> Material.IRON_SWORD;
            case RIFLE   -> Material.CROSSBOW;
            case SMG     -> Material.BOW;
            case SHOTGUN -> Material.SHIELD;
            case SNIPER  -> Material.SPYGLASS;
            case GRENADE -> Material.TNT;
            case GEAR    -> Material.LEATHER_CHESTPLATE;
            case KNIFE   -> Material.STONE_SWORD;
        };
    }

    private static Material entryMaterial(WeaponCategory cat, boolean canAfford) {
        if (!canAfford) return Material.GRAY_STAINED_GLASS_PANE;
        return tabMaterial(cat);
    }

    private static ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
