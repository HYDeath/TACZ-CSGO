package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.ArenaBuyPort;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Single authoritative purchase entry point for Arena. Called on the player entity thread. */
public final class ArenaBuyService implements ArenaBuyPort {
    private record RoundKey(UUID roomId, String roundId) {}

    private final RoomRegistry rooms;
    private final WeaponShop shop;
    private final WeaponGiverPort giver;
    private final Plugin plugin;
    public static final long LIVE_BUY_WINDOW_NANOS = 20L * 1_000_000_000L;

    private final Map<RoundKey, Map<UUID, RoundPurchaseLedger>> ledgers = new HashMap<>();
    private final Map<RoundKey, Map<UUID, BuyResult>> requests = new HashMap<>();
    private final Map<UUID, Long> buyWindowDeadlines = new ConcurrentHashMap<>();

    public ArenaBuyService(RoomRegistry rooms, WeaponShop shop, WeaponGiverPort giver) {
        this(rooms, shop, giver, null);
    }

    public ArenaBuyService(RoomRegistry rooms, WeaponShop shop, WeaponGiverPort giver, Plugin plugin) {
        this.rooms = rooms;
        this.shop = shop;
        this.giver = giver;
        this.plugin = plugin;
    }

    public boolean canBrowse(Player player) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null || session.state() != cn.yaoguang.csgoarena.domain.RoomState.LIVE) return false;
        var participant = session.participant(player.getUniqueId()).orElse(null);
        if (participant == null || participant.disconnected() || participant.team() == Team.SPECTATOR) return false;
        var round = session.match().flatMap(m -> m.currentRound()).orElse(null);
        if (round == null || !isShopOpen(session, round.phase())) return false;
        if (!player.isOnline() || player.isDead()) return false;
        if (round.phase() == RoundPhase.FREEZE) return true;
        String buyzoneSpec = participant.team() == Team.T ? session.def().tBuyzoneSpec() : session.def().ctBuyzoneSpec();
        return ArenaBuyzoneHelper.isInBuyzone(buyzoneSpec, player.getLocation());
    }

    public static boolean isShopPhase(RoundPhase phase) {
        return isShopPhase(phase, cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL);
    }

    public static boolean isShopPhase(RoundPhase phase, cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode mode) {
        if (phase == RoundPhase.FREEZE) return true;
        return mode == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH
                && phase == RoundPhase.LIVE;
    }

    public boolean isShopOpen(RoomSession session, RoundPhase phase) {
        if (session == null || phase == null) return false;
        if (isShopPhase(phase, session.def().gameMode())) return true;
        return session.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL
                && phase == RoundPhase.LIVE
                && isLiveBuyWindowOpen(session.id());
    }

    public void startLiveBuyWindow(UUID roomId) {
        if (roomId == null) return;
        buyWindowDeadlines.put(roomId, System.nanoTime() + LIVE_BUY_WINDOW_NANOS);
    }

    public void clearBuyWindow(UUID roomId) {
        if (roomId != null) buyWindowDeadlines.remove(roomId);
    }

    public boolean isLiveBuyWindowOpen(UUID roomId) {
        Long deadline = roomId == null ? null : buyWindowDeadlines.get(roomId);
        return deadline != null && System.nanoTime() < deadline;
    }

    public int buyWindowSecondsLeft(UUID roomId) {
        Long deadline = roomId == null ? null : buyWindowDeadlines.get(roomId);
        if (deadline == null) return 0;
        return (int) Math.max(0, Math.ceil((deadline - System.nanoTime()) / 1_000_000_000.0));
    }

    public synchronized void beginRound(UUID roomId, String roundId) {
        clearBuyWindow(roomId);
        RoundKey key = new RoundKey(roomId, roundId);
        ledgers.putIfAbsent(key, new HashMap<>());
        requests.putIfAbsent(key, new HashMap<>());
        ledgers.keySet().removeIf(old -> old.roomId().equals(roomId) && !old.equals(key));
        requests.keySet().removeIf(old -> old.roomId().equals(roomId) && !old.equals(key));
    }

    public synchronized void endRound(UUID roomId) {
        clearBuyWindow(roomId);
        ledgers.keySet().removeIf(key -> key.roomId().equals(roomId));
        requests.keySet().removeIf(key -> key.roomId().equals(roomId));
    }

    @Override
    public synchronized BuyResult buy(Player player, String roundId, String itemId, int quantity, UUID requestId) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) return BuyResult.failure(requestId, BuyFailureCode.NOT_IN_ARENA, itemId, 0);
        RoundKey key = new RoundKey(session.id(), roundId);
        BuyResult prior = requests.computeIfAbsent(key, ignored -> new HashMap<>()).get(requestId);
        if (prior != null) return prior;
        var participant = session.participant(player.getUniqueId()).orElse(null);
        if (participant == null) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_PARTICIPANT, itemId, balance(session, player)));
        if (participant.disconnected() || participant.team() == Team.SPECTATOR)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_PARTICIPANT, itemId, balance(session, player)));
        if (session.state() != cn.yaoguang.csgoarena.domain.RoomState.LIVE)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.ROUND_ENDED, itemId, balance(session, player)));
        var round = session.match().flatMap(m -> m.currentRound()).orElse(null);
        if (round == null || !round.id().equals(roundId)) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.ROUND_ENDED, itemId, balance(session, player)));
        if (!isShopOpen(session, round.phase())) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_FREEZE, itemId, balance(session, player)));
        if (!player.isOnline() || player.isDead()) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_ALIVE, itemId, balance(session, player)));
        if (round.phase() != RoundPhase.FREEZE) {
            String buyzoneSpec = participant.team() == Team.T ? session.def().tBuyzoneSpec() : session.def().ctBuyzoneSpec();
            if (!ArenaBuyzoneHelper.isInBuyzone(buyzoneSpec, player.getLocation()))
                return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_IN_BUYZONE, itemId, balance(session, player)));
        }
        if (quantity != 1) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.INVALID_QUANTITY, itemId, balance(session, player)));
        ShopEntry entry = shop.find(itemId).orElse(null);
        if (entry == null) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.UNKNOWN_ITEM, itemId, balance(session, player)));
        if (!ShopCatalogPolicy.isAllowed(entry.gunId(), shop.allowedNamespaces()))
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.UNKNOWN_ITEM, itemId, balance(session, player)));
        if (!entry.availableFor(participant.team())) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.TEAM_RESTRICTED, itemId, balance(session, player)));
        Map<UUID, RoundPurchaseLedger> roomLedgers = ledgers.computeIfAbsent(key, ignored -> new HashMap<>());
        RoundPurchaseLedger ledger = roomLedgers.computeIfAbsent(player.getUniqueId(), ignored -> new RoundPurchaseLedger(roundId));

        LoadoutSlot slot = entry.slot();
        List<String> owned = ownedInSlot(player, slot);
        LoadoutReplacePolicy.Outcome outcome = LoadoutReplacePolicy.decide(
                slot, owned, entry.gunId(), ledger.count(player.getUniqueId(), entry.gunId()), entry.limitPerRound());
        if (outcome == LoadoutReplacePolicy.Outcome.ALREADY_OWNED)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.ALREADY_OWNED, itemId, balance(session, player)));
        if (outcome == LoadoutReplacePolicy.Outcome.STACK_LIMIT)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.CATEGORY_LIMIT, itemId, balance(session, player)));

        var economy = session.matchEconomy();
        int price = entry.price();
        if (slot == LoadoutSlot.ARMOR) {
            price = LoadoutReplacePolicy.armorPrice(entry.gunId(), price,
                    shop.find(ArenaArmorItems.VEST_TOKEN).map(ShopEntry::price).orElse(0),
                    owned.contains(ArenaArmorItems.VEST_TOKEN), owned.contains(ArenaArmorItems.HELMET_TOKEN));
        }
        if (price > 0 && (economy == null || !economy.deduct(player.getUniqueId(), price)))
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.INSUFFICIENT_FUNDS, itemId, balance(session, player)));

        List<ItemStack> displaced = List.of();
        if (outcome == LoadoutReplacePolicy.Outcome.REPLACE) {
            displaced = takeSlot(player, slot);
        }

        boolean delivered = deliver(player, entry);
        if (!delivered) {
            restoreTaken(player, displaced);
            if (price > 0 && economy != null) economy.add(player.getUniqueId(), price);
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.DELIVERY_FAILED, itemId,
                    economy == null ? 0 : economy.balance(player.getUniqueId())));
        }
        if (BuyReplaceDropPolicy.dropsAtFeet(slot)) {
            dropTaken(player, displaced);
        }
        if (slot == LoadoutSlot.PRIMARY || slot == LoadoutSlot.SECONDARY
                || slot == LoadoutSlot.MELEE || slot == LoadoutSlot.GRENADE) {
            player.getInventory().setHeldItemSlot(HotbarSlots.forId(entry.gunId()));
        }
        if (slot.replacesOnBuy()) ledger.replaceSlot(player.getUniqueId(), slot, itemId, shop);
        else ledger.add(player.getUniqueId(), itemId);
        int bal = economy == null ? 0 : economy.balance(player.getUniqueId());
        return remember(key, requestId, new BuyResult(requestId, true, BuyFailureCode.NONE, itemId, price, 0, bal));
    }

    private boolean deliver(Player player, ShopEntry entry) {
        if (entry.isGear()) return giveGear(player, entry.gunId());
        WeaponGiverPort.MutationResult result = switch (entry.delivery()) {
            case MELEE -> giver.giveMelee(player, entry.gunId());
            case THROWABLE -> giver.giveThrowable(player, entry.gunId());
            case GUN -> giver.giveGun(player, entry.gunId());
            case GEAR -> WeaponGiverPort.MutationResult.INVALID_ITEM;
        };
        if (result != WeaponGiverPort.MutationResult.SUCCESS) return false;
        if (entry.delivery() == ShopDelivery.GUN) {
            giver.normalizeKitAmmo(player);
        }
        return true;
    }

    private List<String> ownedInSlot(Player player, LoadoutSlot slot) {
        List<String> owned = new ArrayList<>();
        if (slot == LoadoutSlot.ARMOR) {
            String chest = ArenaArmorItems.shopToken(player.getInventory().getChestplate());
            String helm = ArenaArmorItems.shopToken(player.getInventory().getHelmet());
            // A vest that has lost armor points counts as missing: it can be bought again.
            if ((ArenaArmorItems.VEST_TOKEN.equals(chest) || ArenaArmorItems.HELMET_TOKEN.equals(chest))
                    && ArenaArmorItems.isFullVest(player.getInventory().getChestplate())) {
                owned.add(ArenaArmorItems.VEST_TOKEN);
            }
            if (ArenaArmorItems.HELMET_TOKEN.equals(helm)) owned.add(ArenaArmorItems.HELMET_TOKEN);
            return owned;
        }
        if (slot == LoadoutSlot.UTILITY) {
            for (ItemStack item : player.getInventory().getContents()) {
                if (isDefuseKit(item)) owned.add("DEFUSE_KIT");
                String id = item == null ? null : giver.readKitIdentity(item);
                if (ShopCatalogPolicy.isZeus(id)) owned.add(id);
            }
            return owned;
        }
        for (ItemStack item : player.getInventory().getContents()) {
            if (item == null || !giver.isArenaKitItem(item)) continue;
            String id = giver.readKitIdentity(item);
            if (id == null || !BuyReplaceDropPolicy.matchesDisplaced(slot, id)) continue;
            // Grenades are counted one by one: two flashbangs sit in one stack.
            int copies = slot == LoadoutSlot.GRENADE ? Math.max(1, item.getAmount()) : 1;
            for (int i = 0; i < copies; i++) owned.add(id);
        }
        return owned;
    }

    private List<ItemStack> takeSlot(Player player, LoadoutSlot slot) {
        List<ItemStack> taken = new ArrayList<>();
        var inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        if (contents != null) {
            for (int i = 0; i < contents.length; i++) {
                ItemStack item = contents[i];
                if (!isDisplacedKit(item, slot)) continue;
                taken.add(item.clone());
                inventory.setItem(i, null);
            }
        }
        ItemStack offhand = inventory.getItemInOffHand();
        if (isDisplacedKit(offhand, slot)) {
            taken.add(offhand.clone());
            inventory.setItemInOffHand(null);
        }
        return taken;
    }

    private boolean isDisplacedKit(ItemStack item, LoadoutSlot slot) {
        if (item == null || !giver.isArenaKitItem(item)) return false;
        return BuyReplaceDropPolicy.matchesDisplaced(slot, giver.readKitIdentity(item));
    }

    private void restoreTaken(Player player, List<ItemStack> taken) {
        if (taken == null || taken.isEmpty()) return;
        for (ItemStack item : taken) {
            var leftover = player.getInventory().addItem(item);
            leftover.values().forEach(stack -> player.getWorld().dropItemNaturally(player.getLocation(), stack));
        }
    }

    private void dropTaken(Player player, List<ItemStack> taken) {
        if (taken == null || taken.isEmpty()) return;
        ArenaItemLifecycleListener drops = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                ? arena.getItemLifecycle() : null;
        for (ItemStack item : taken) {
            if (drops != null) drops.dropBuyReplace(player, item);
            else player.getWorld().dropItemNaturally(player.getLocation(), item);
        }
    }

    private boolean giveGear(Player player, String itemId) {
        if ("DEFUSE_KIT".equals(itemId)) {
            if (ownedInSlot(player, LoadoutSlot.UTILITY).contains("DEFUSE_KIT")) return false;
            ItemStack shears = new ItemStack(Material.SHEARS);
            ItemMeta meta = shears.getItemMeta();
            if (meta != null) {
                meta.setDisplayName("§b拆弹器");
                meta.setLore(List.of("§7缩短拆除 C4 所需时间"));
                if (plugin != null) {
                    meta.getPersistentDataContainer().set(
                            new NamespacedKey(plugin, "defuse_kit"), PersistentDataType.BYTE, (byte) 1);
                }
                shears.setItemMeta(meta);
            }
            if (player.getInventory().getItem(HotbarSlots.DEFUSE) == null
                    || player.getInventory().getItem(HotbarSlots.DEFUSE).getType().isAir()) {
                player.getInventory().setItem(HotbarSlots.DEFUSE, shears);
            } else {
                player.getInventory().addItem(shears);
            }
            return true;
        }
        if ("KEVLAR_HELMET".equals(itemId)) {
            if (!ArenaArmorItems.isFullVest(player.getInventory().getChestplate())) {
                player.getInventory().setChestplate(ArenaArmorItems.vest(plugin));
            }
            if (!ArenaArmorItems.isHelmet(player.getInventory().getHelmet())) {
                player.getInventory().setHelmet(ArenaArmorItems.helmet(plugin));
            }
            return ArenaArmorItems.isVest(player.getInventory().getChestplate())
                    && ArenaArmorItems.isHelmet(player.getInventory().getHelmet());
        }
        if ("KEVLAR".equals(itemId)) {
            if (ArenaArmorItems.isFullVest(player.getInventory().getChestplate())) return false;
            player.getInventory().setChestplate(ArenaArmorItems.vest(plugin));
            return ArenaArmorItems.isVest(player.getInventory().getChestplate());
        }
        return false;
    }

    private boolean isDefuseKit(ItemStack item) {
        if (item == null || item.getType() != Material.SHEARS || !item.hasItemMeta() || plugin == null) return false;
        return item.getItemMeta().getPersistentDataContainer()
                .has(new NamespacedKey(plugin, "defuse_kit"), PersistentDataType.BYTE);
    }

    private BuyResult remember(RoundKey key, UUID id, BuyResult result) {
        requests.computeIfAbsent(key, ignored -> new HashMap<>()).put(id, result);
        return result;
    }

    private int balance(RoomSession session, Player player) {
        return session.matchEconomy() == null ? 0 : session.matchEconomy().balance(player.getUniqueId());
    }
}
