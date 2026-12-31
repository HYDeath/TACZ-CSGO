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

    /** The round purchases belong to right now. */
    public record BuyRound(String id, RoundPhase phase) {}

    /** The current round; a deathmatch has none and counts as one long live round. */
    public static java.util.Optional<BuyRound> buyRound(RoomSession session) {
        if (session == null) return java.util.Optional.empty();
        if (isDeathmatch(session)) {
            return session.match().map(match -> new BuyRound("tdm:" + match.id(), RoundPhase.LIVE));
        }
        return session.match().flatMap(match -> match.currentRound())
                .map(round -> new BuyRound(round.id(), round.phase()));
    }

    /** CS2 deathmatch: every weapon is free and can be bought anywhere, at any time. */
    private static boolean isDeathmatch(RoomSession session) {
        return session.def().gameMode() == cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH;
    }

    public boolean canBrowse(Player player) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null || session.state() != cn.yaoguang.csgoarena.domain.RoomState.LIVE) return false;
        var participant = session.participant(player.getUniqueId()).orElse(null);
        if (participant == null || participant.disconnected() || participant.team() == Team.SPECTATOR) return false;
        BuyRound round = buyRound(session).orElse(null);
        if (round == null || !isShopOpen(session, round.phase())) return false;
        if (!player.isOnline() || player.isDead()) return false;
        if (!session.isAlive(round.id(), player.getUniqueId())) return false;
        if (round.phase() == RoundPhase.FREEZE || isDeathmatch(session)) return true;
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

    public void startLiveBuyWindow(UUID roomId, int seconds) {
        if (roomId == null) return;
        buyWindowDeadlines.put(roomId, System.nanoTime() + seconds * 1_000_000_000L);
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

    /** Nobody waits longer than this for the equipment of a round. */
    private static final int EQUIP_TICKS = 40;

    /**
     * Runs a purchase once the player has the equipment of the round. It is handed out a moment after the round
     * began and takes the place of everything carried before: a gun bought earlier was paid for and then gone.
     * Call it on the player's thread; what is bought in a row stays in order.
     */
    public void whenEquipped(Player player, Runnable purchase) { whenEquipped(player, purchase, EQUIP_TICKS); }

    private void whenEquipped(Player player, Runnable purchase, int ticks) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        BuyRound round = buyRound(session).orElse(null);
        if (ticks <= 0 || plugin == null || round == null || isDeathmatch(session)
                || !session.isAlive(round.id(), player.getUniqueId())
                || session.isEquipped(round.id(), player.getUniqueId())) {
            purchase.run();
            return;
        }
        player.getScheduler().runDelayed(plugin, task -> whenEquipped(player, purchase, ticks - 1), null, 1L);
    }

    public synchronized void beginRound(UUID roomId, String roundId) {
        clearBuyWindow(roomId);
        RoundKey key = new RoundKey(roomId, roundId);
        ledgers.putIfAbsent(key, new HashMap<>());
        requests.putIfAbsent(key, new HashMap<>());
        ledgers.keySet().removeIf(old -> old.roomId().equals(roomId) && !old.equals(key));
        requests.keySet().removeIf(old -> old.roomId().equals(roomId) && !old.equals(key));
    }

    /** Somebody is back in the warm-up: what they had bought before is gone. */
    public synchronized void newLife(UUID roomId, UUID playerId) {
        ledgers.forEach((key, players) -> { if (key.roomId().equals(roomId)) players.remove(playerId); });
    }

    public synchronized void endRound(UUID roomId) {
        clearBuyWindow(roomId);
        ledgers.keySet().removeIf(key -> key.roomId().equals(roomId));
        requests.keySet().removeIf(key -> key.roomId().equals(roomId));
    }

    /** A gun this player may ask the own side for now, or null. Called on the player's thread. */
    public ShopEntry askable(Player player, String itemId) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        ShopEntry entry = shop.find(itemId).orElse(null);
        if (session == null || entry == null || isDeathmatch(session) || entry.delivery() != ShopDelivery.GUN
                || entry.slot() != LoadoutSlot.PRIMARY && entry.slot() != LoadoutSlot.SECONDARY || !canBrowse(player)) return null;
        Team team = session.participant(player.getUniqueId()).map(RoomSession.Participant::team).orElse(null);
        return entry.availableFor(team) && ShopCatalogPolicy.isAllowed(entry.gunId(), shop.allowedNamespaces())
                && WeaponGroupPolicy.allows(session.def().rules(), entry) ? entry : null;
    }

    /**
     * As if the player had bought it, only that somebody of the own side pays. It cannot be given back, or the money
     * would change hands. Called on the player's thread.
     */
    public BuyResult buyFor(Player player, UUID payer, String roundId, String itemId, UUID requestId) {
        return buy(player, payer, roundId, itemId, 1, requestId);
    }

    @Override
    public BuyResult buy(Player player, String roundId, String itemId, int quantity, UUID requestId) {
        return buy(player, player.getUniqueId(), roundId, itemId, quantity, requestId);
    }

    private synchronized BuyResult buy(Player player, UUID payer, String roundId, String itemId, int quantity, UUID requestId) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null) return BuyResult.failure(requestId, BuyFailureCode.NOT_IN_ARENA, itemId, 0);
        RoundKey key = new RoundKey(session.id(), roundId);
        BuyResult prior = requests.computeIfAbsent(key, ignored -> new HashMap<>()).get(requestId);
        if (prior != null) return prior;
        var participant = session.participant(player.getUniqueId()).orElse(null);
        if (participant == null) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_PARTICIPANT, itemId, balance(session, player)));
        if (participant.disconnected() || participant.team() == Team.SPECTATOR)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_PARTICIPANT, itemId, balance(session, player)));
        // On his way out: the gun would end up among his own things.
        boolean leaving = session.isClosing() || plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                && arena.getPlayerLifecycle() != null && arena.getPlayerLifecycle().isTransitioning(player.getUniqueId());
        if (leaving || session.state() != cn.yaoguang.csgoarena.domain.RoomState.LIVE)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.ROUND_ENDED, itemId, balance(session, player)));
        BuyRound round = buyRound(session).orElse(null);
        boolean deathmatch = isDeathmatch(session);
        if (round == null || !round.id().equals(roundId)) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.ROUND_ENDED, itemId, balance(session, player)));
        if (!isShopOpen(session, round.phase())) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_FREEZE, itemId, balance(session, player)));
        if (!player.isOnline() || player.isDead() || !session.isAlive(round.id(), player.getUniqueId())) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_ALIVE, itemId, balance(session, player)));
        if (round.phase() != RoundPhase.FREEZE && !deathmatch) {
            String buyzoneSpec = participant.team() == Team.T ? session.def().tBuyzoneSpec() : session.def().ctBuyzoneSpec();
            if (!ArenaBuyzoneHelper.isInBuyzone(buyzoneSpec, player.getLocation()))
                return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.NOT_IN_BUYZONE, itemId, balance(session, player)));
        }
        if (quantity != 1) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.INVALID_QUANTITY, itemId, balance(session, player)));
        ShopEntry entry = shop.find(itemId).orElse(null);
        if (entry == null) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.UNKNOWN_ITEM, itemId, balance(session, player)));
        if (!ShopCatalogPolicy.isAllowed(entry.gunId(), shop.allowedNamespaces()))
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.UNKNOWN_ITEM, itemId, balance(session, player)));
        if (!WeaponGroupPolicy.allows(session.def().rules(), entry))
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.UNKNOWN_ITEM, itemId, balance(session, player)));
        if (!entry.availableFor(participant.team())) return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.TEAM_RESTRICTED, itemId, balance(session, player)));
        Map<UUID, RoundPurchaseLedger> roomLedgers = ledgers.computeIfAbsent(key, ignored -> new HashMap<>());
        RoundPurchaseLedger ledger = roomLedgers.computeIfAbsent(player.getUniqueId(), ignored -> new RoundPurchaseLedger(roundId));

        LoadoutSlot slot = entry.slot();
        List<String> owned = ownedInSlot(player, slot);
        LoadoutReplacePolicy.Outcome outcome = LoadoutReplacePolicy.decide(
                slot, owned, entry.gunId(), deathmatch ? 0 : ledger.count(player.getUniqueId(), entry.gunId()), entry.limitPerRound());
        if (outcome == LoadoutReplacePolicy.Outcome.ALREADY_OWNED)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.ALREADY_OWNED, itemId, balance(session, player)));
        if (outcome == LoadoutReplacePolicy.Outcome.STACK_LIMIT)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.CATEGORY_LIMIT, itemId, balance(session, player)));
        // CS2: four grenades a round, thrown ones included.
        boolean grenade = slot == LoadoutSlot.GRENADE;
        if (grenade && !deathmatch && ledger.grenades(player.getUniqueId()) >= GrenadeKind.MAX_CARRIED_TOTAL)
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.CATEGORY_LIMIT, itemId, balance(session, player)));

        var economy = session.matchEconomy();
        int price = price(entry, owned, deathmatch);
        if (price > 0 && (economy == null || !economy.deduct(payer, price)))
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.INSUFFICIENT_FUNDS, itemId, balance(session, player)));

        boolean hadVest = owned.contains(ArenaArmorItems.VEST_TOKEN);
        boolean hadHelmet = owned.contains(ArenaArmorItems.HELMET_TOKEN);
        List<ItemStack> displaced = List.of();
        Map<ItemStack, Integer> reserves = new java.util.IdentityHashMap<>();
        if (outcome == LoadoutReplacePolicy.Outcome.REPLACE) {
            displaced = takeSlot(player, slot);
            // The old gun keeps its own spare ammo.
            for (ItemStack old : displaced) reserves.put(old, giver.takeReserve(player, old));
        }

        boolean delivered = deliver(player, entry);
        if (!delivered) {
            restoreTaken(player, displaced);
            reserves.forEach((old, rounds) -> giver.giveReserve(player, old, rounds));
            if (price > 0 && economy != null) economy.add(payer, price);
            return remember(key, requestId, BuyResult.failure(requestId, BuyFailureCode.DELIVERY_FAILED, itemId,
                    economy == null ? 0 : economy.balance(player.getUniqueId())));
        }
        if (BuyReplaceDropPolicy.dropsAtFeet(slot)) {
            dropTaken(player, displaced, reserves);
        }
        if (slot == LoadoutSlot.PRIMARY || slot == LoadoutSlot.SECONDARY
                || slot == LoadoutSlot.MELEE || slot == LoadoutSlot.GRENADE) {
            player.getInventory().setHeldItemSlot(HotbarSlots.find(player.getInventory(), entry.gunId(), giver::readKitIdentity));
        }
        ledger.add(player.getUniqueId(), new RoundPurchaseLedger.Purchase(itemId, payer.equals(player.getUniqueId()) ? price : 0,
                slot == LoadoutSlot.ARMOR && !hadVest,
                ArenaArmorItems.HELMET_TOKEN.equals(entry.gunId()) && !hadHelmet), grenade);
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
        // A new gun comes full with its own reserve; the others keep what they have left.
        return result == WeaponGiverPort.MutationResult.SUCCESS;
    }

    private int price(ShopEntry entry, List<String> owned, boolean deathmatch) {
        if (deathmatch) return 0;
        if (entry.slot() != LoadoutSlot.ARMOR) return entry.price();
        return LoadoutReplacePolicy.armorPrice(entry.gunId(), entry.price(),
                shop.find(ArenaArmorItems.VEST_TOKEN).map(ShopEntry::price).orElse(0),
                owned.contains(ArenaArmorItems.VEST_TOKEN), owned.contains(ArenaArmorItems.HELMET_TOKEN));
    }

    /** What this player would pay now, for the menu: nothing in a deathmatch, and only the missing half of the armor. */
    public int priceFor(Player player, ShopEntry entry) {
        boolean deathmatch = rooms.findByPlayer(player.getUniqueId()).map(ArenaBuyService::isDeathmatch).orElse(false);
        return price(entry, !deathmatch && entry.slot() == LoadoutSlot.ARMOR ? ownedInSlot(player, LoadoutSlot.ARMOR) : List.of(), deathmatch);
    }

    /** What the player gets back for this item now, or -1 when it cannot be given back. */
    public synchronized int refundFor(Player player, String itemId) {
        RoundPurchaseLedger.Purchase purchase = refundable(player, itemId);
        return purchase == null ? -1 : purchase.paid();
    }

    /** CS2 (sv_sellback_enabled 1): what was bought this round and is unused can be given back. */
    public synchronized BuyResult sell(Player player, String itemId) {
        UUID requestId = UUID.randomUUID();
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        RoundPurchaseLedger.Purchase purchase = refundable(player, itemId);
        ShopEntry entry = shop.find(itemId).orElse(null);
        if (session == null || purchase == null || entry == null || !takeBack(player, entry, purchase)) {
            return BuyResult.failure(requestId, BuyFailureCode.REFUND_FAILED, itemId, session == null ? 0 : balance(session, player));
        }
        String roundId = buyRound(session).map(BuyRound::id).orElseThrow();
        ledgers.get(new RoundKey(session.id(), roundId)).get(player.getUniqueId())
                .remove(player.getUniqueId(), purchase, entry.slot() == LoadoutSlot.GRENADE);
        if (session.matchEconomy() != null) session.matchEconomy().add(player.getUniqueId(), purchase.paid());
        return new BuyResult(requestId, true, BuyFailureCode.NONE, itemId, 0, purchase.paid(), balance(session, player));
    }

    private RoundPurchaseLedger.Purchase refundable(Player player, String itemId) {
        RoomSession session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        BuyRound round = buyRound(session).orElse(null);
        ShopEntry entry = shop.find(itemId).orElse(null);
        if (round == null || entry == null || isDeathmatch(session) || !canBrowse(player)) return null;
        RoundPurchaseLedger ledger = ledgers.getOrDefault(new RoundKey(session.id(), round.id()), Map.of())
                .get(player.getUniqueId());
        RoundPurchaseLedger.Purchase purchase = ledger == null ? null
                : ledger.last(player.getUniqueId(), itemId).orElse(null);
        return purchase == null || purchase.paid() <= 0 || !stillUnused(player, entry, purchase) ? null : purchase;
    }

    private boolean stillUnused(Player player, ShopEntry entry, RoundPurchaseLedger.Purchase purchase) {
        var inventory = player.getInventory();
        if (entry.slot() == LoadoutSlot.ARMOR) {
            if (purchase.vest() && !ArenaArmorItems.isFullVest(inventory.getChestplate())) return false;
            boolean helmet = ArenaArmorItems.isHelmet(inventory.getHelmet());
            // A vest under a helmet bought later goes back after the helmet.
            return purchase.helmet() ? helmet : !helmet || !boughtHelmet(player);
        }
        return findOwned(player, entry) >= 0;
    }

    private boolean boughtHelmet(Player player) {
        return ledgers.values().stream().map(byPlayer -> byPlayer.get(player.getUniqueId()))
                .filter(java.util.Objects::nonNull)
                .flatMap(ledger -> ledger.last(player.getUniqueId(), ArenaArmorItems.HELMET_TOKEN).stream())
                .anyMatch(RoundPurchaseLedger.Purchase::helmet);
    }

    private int findOwned(Player player, ShopEntry entry) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getSize(); i++) {
            ItemStack item = inventory.getItem(i);
            if (item == null || item.getType().isAir()) continue;
            if ("DEFUSE_KIT".equals(entry.gunId())) {
                if (isDefuseKit(item)) return i;
                continue;
            }
            if (!giver.isArenaKitItem(item) || !entry.gunId().equals(giver.readKitIdentity(item))) continue;
            if (entry.delivery() != ShopDelivery.GUN || giver.isUnused(player, item)) return i;
        }
        return -1;
    }

    private boolean takeBack(Player player, ShopEntry entry, RoundPurchaseLedger.Purchase purchase) {
        var inventory = player.getInventory();
        if (entry.slot() == LoadoutSlot.ARMOR) {
            if (purchase.vest()) inventory.setChestplate(null);
            if (purchase.helmet()) inventory.setHelmet(null);
            return true;
        }
        int slot = findOwned(player, entry);
        if (slot < 0) return false;
        ItemStack item = inventory.getItem(slot);
        if (entry.delivery() == ShopDelivery.GUN) giver.takeReserve(player, item);
        if (item.getAmount() > 1) item.setAmount(item.getAmount() - 1);
        else inventory.setItem(slot, null);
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

    private void dropTaken(Player player, List<ItemStack> taken, Map<ItemStack, Integer> reserves) {
        if (taken == null || taken.isEmpty()) return;
        ArenaItemLifecycleListener drops = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                ? arena.getItemLifecycle() : null;
        for (ItemStack item : taken) {
            if (drops != null) drops.dropBuyReplace(player, item, reserves.getOrDefault(item, 0));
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
            return HotbarSlots.put(player.getInventory(), shears, HotbarSlots.DEFUSE, false) >= 0;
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
