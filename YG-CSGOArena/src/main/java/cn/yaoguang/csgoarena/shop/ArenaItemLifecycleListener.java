package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.*;

/** Enforces explicit CSGO drop/pickup rules for Arena proxy items. */
public final class ArenaItemLifecycleListener implements Listener {
    /** The single authoritative C4 throwable id given to the round's carrier. */
    public static final String C4_THROWABLE_ID = "lrtactical:c4";

    private static final String SWAP = "SWAP";
    /** Its number in the inventory of a player. */
    private static final int OFF_HAND = 40;

    private final Plugin plugin;
    private final RoomRegistry rooms;
    private final WeaponShop shop;
    private final WeaponGiverPort giver;
    private final DropIndex drops = new DropIndex();
    private final NamespacedKey reasonKey;
    private final NamespacedKey identityKey;
    private final NamespacedKey reserveKey;
    private final java.util.Map<UUID, Location> lastHeldC4 = new java.util.concurrent.ConcurrentHashMap<>();
    private final cn.yaoguang.csgoarena.service.ArenaPlayerLifecycleService lifecycle;
    private final cn.yaoguang.csgoarena.service.BombRuntimeService bombs;

    public ArenaItemLifecycleListener(Plugin plugin, RoomRegistry rooms, WeaponShop shop, WeaponGiverPort giver) {
        this.plugin = plugin;
        this.rooms = rooms;
        this.shop = shop;
        this.giver = giver;
        this.lifecycle = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                ? arena.getPlayerLifecycle() : null;
        this.bombs = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                ? arena.getBombRuntime() : null;
        this.reasonKey = new NamespacedKey(plugin, "arena_drop_reason");
        this.identityKey = new NamespacedKey(plugin, "arena_drop_identity");
        this.reserveKey = new NamespacedKey(plugin, "arena_drop_reserve");
    }

    private boolean isC4(ItemStack item) {
        return item != null && C4_THROWABLE_ID.equals(giver.readThrowableId(item));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (closesScreen(event.getPlayer())) return;
        if (isTransitionLocked(event.getPlayer()) || mustStayPut(event.getPlayer(), event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            // His client has already taken the stack out of the hand
            event.getPlayer().getScheduler().run(plugin, task -> event.getPlayer().updateInventory(), null);
            return;
        }
        RoomSession session = activeSession(event.getPlayer());
        if (session == null) return;
        ItemStack stack = event.getItemDrop().getItemStack();
        String type = shopType(stack);
        if (type == null) return;
        // What he still holds from the warm-up or the last half is taken away in a moment, and nobody may save it on the ground.
        boolean leftOver = session.match().flatMap(cn.yaoguang.csgoarena.domain.Match::currentRound)
                .filter(round -> round.phase() == cn.yaoguang.csgoarena.domain.RoundPhase.FREEZE)
                .map(round -> !session.isEquipped(round.id(), event.getPlayer().getUniqueId())).orElse(false);
        if ("melee".equals(type) || leftOver) {
            event.setCancelled(true);
            return;
        }
        event.getItemDrop().getPersistentDataContainer().set(reasonKey, PersistentDataType.STRING, "PLAYER_DROP");
        event.getItemDrop().getPersistentDataContainer().set(identityKey, PersistentDataType.STRING, UUID.randomUUID().toString());
        event.getItemDrop().setPersistent(false);
        rememberReserve(event.getItemDrop(), giver.takeReserve(event.getPlayer(), stack));
        applyToss(event.getItemDrop(), event.getPlayer().getLocation().getDirection(), -1, giver.movement(event.getPlayer()));
        drops.put(event.getItemDrop(), session, type);
        if (isC4(stack) && bombs != null) {
            Location dropAt = event.getItemDrop().getLocation();
            bombs.onCarrierDrop(session, event.getPlayer().getUniqueId(),
                    dropAt.getWorld().getName(), dropAt.getX(), dropAt.getY(), dropAt.getZ());
            bombs.bindDropEntity(session, event.getItemDrop());
            guardC4(event.getItemDrop(), session, event.getPlayer().getLocation());
        }
        handEmptied(event.getPlayer());
    }

    /**
     * The screen of a player is closed before his inventory is saved, and there is no room for what he had on the cursor.
     * Cancelled by anybody it would be gone, so it lies there until he comes for it himself.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onScreenClosed(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        Item item = event.getItemDrop();
        if (!closesScreen(player) || ArenaMatchInventory.isArenaItem(item.getItemStack(), giver, plugin)) return;
        event.setCancelled(false);
        item.setOwner(player.getUniqueId());
        item.setCanMobPickup(false);
        item.setUnlimitedLifetime(true);
        Location at = item.getLocation();
        player.sendMessage("§e[Arena] 背包满了，你手上的物品掉在 " + at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ()
                + "，只有你能捡，离开比赛后记得回来拿。");
    }

    private boolean closesScreen(Player player) {
        return lifecycle != null && lifecycle.isClosingScreen(player.getUniqueId());
    }

    /** Whether this is no item of the match while the player's own inventory is saved. */
    private boolean mustStayPut(Player player, ItemStack item) {
        UUID id = player.getUniqueId();
        return !isEmpty(item) && lifecycle != null && lifecycle.hasPending(id) && ArenaKitItemPolicy.mustStayPut(
                rooms.findByPlayer(id).isPresent(), ArenaMatchInventory.isArenaItem(item, giver, plugin));
    }

    /**
     * Something has left the hand for good: the next weapon comes up. On the thread of the player, and not at once: in
     * the event of a drop the server still compares the slot the item came from.
     */
    public void handEmptied(Player player) {
        var client = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena ? arena.getArenaClientPort() : null;
        player.getScheduler().runDelayed(plugin, task -> {
            if (activeSession(player) == null || isTransitionLocked(player)
                    || player.isDead() || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
            NextWeapon.takeUp(player, giver, slot -> classifyStack(player.getInventory().getItem(slot)));
        }, null, NextWeapon.waitTicks(client != null && client.hasMatchClient(player), player.getPing()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(PlayerAttemptPickupItemEvent event) {
        if (isTransitionLocked(event.getPlayer()) || mustStayPut(event.getPlayer(), event.getItem().getItemStack())) {
            event.setCancelled(true);
            return;
        }
        if (!shouldGatePickup(event.getItem())) return;
        if (!allowPickup(event.getPlayer(), event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            if (drops.contains(event.getItem().getUniqueId())) event.setCancelled(true);
            return;
        }
        if (isTransitionLocked(player) || mustStayPut(player, event.getItem().getItemStack())) {
            event.setCancelled(true);
            return;
        }
        if (!shouldGatePickup(event.getItem())) return;
        event.setCancelled(true); // the item is handed over below, into its own slot
        if (allowPickup(player, event.getItem())) takeUp(player, event.getItem());
    }

    /** Two equal grenades must stay two items: a player may have room for only one. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMerge(org.bukkit.event.entity.ItemMergeEvent event) {
        if (isArenaMarked(event.getEntity()) || isArenaMarked(event.getTarget())) event.setCancelled(true);
    }

    /**
     * The use key on something that lies there: it is taken up, and with a full slot the own gun stays in its place.
     * The client only says which one it is, everything else is looked at here. On the thread of the player.
     *
     * @param entity the number the client knows the item by
     */
    public void use(Player player, int entity) {
        RoomSession session = activeSession(player);
        if (session == null || isTransitionLocked(player) || player.isDead()
                || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        if (round != null && !session.isAlive(round.id(), player.getUniqueId())) return;
        Item item = null;
        for (org.bukkit.entity.Entity near : player.getNearbyEntities(4.0, 4.0, 4.0)) {
            if (near.getEntityId() == entity && near instanceof Item found) item = found;
        }
        if (item == null || !item.isValid() || item.getPickupDelay() > 0 || !shouldGatePickup(item)
                || !sees(player, item) || !mayTake(player, item)) return;
        ItemStack stack = item.getItemStack();
        LoadoutSlotPolicy.OccupancySlot kind = classifyStack(stack);
        boolean gun = kind == LoadoutSlotPolicy.OccupancySlot.PRIMARY || kind == LoadoutSlotPolicy.OccupancySlot.SECONDARY;
        int better = HotbarSlots.forId(giver.readKitIdentity(stack));
        int held = player.getInventory().getHeldItemSlot();
        int slot = hasRoom(player, stack) ? takeUp(player, item) : gun ? swap(player, session, item, kind) : -1;
        // The better gun comes up, and the one that takes the place of what was in the hand.
        if (gun && slot >= 0 && slot <= HotbarSlots.LAST && held <= HotbarSlots.MELEE && better <= held) NextWeapon.hold(player, slot, giver);
    }

    /** @return the slot the new gun is in, -1 when nothing was swapped */
    private int swap(Player player, RoomSession session, Item item, LoadoutSlotPolicy.OccupancySlot kind) {
        var inventory = player.getInventory();
        int from = -1;
        for (int i = 0; i < 36 && from < 0; i++) if (classifyStack(inventory.getItem(i)) == kind) from = i;
        if (from < 0) return -1;
        ItemStack own = inventory.getItem(from).clone();
        Location place = item.getLocation();
        int reserve = giver.takeReserve(player, own);
        inventory.setItem(from, null);
        int slot = takeUp(player, item);
        if (slot < 0) {
            inventory.setItem(from, own);
            giver.giveReserve(player, own, reserve);
            return -1;
        }
        spawnDrop(place.getWorld(), place, session, own, "gun", SWAP, reserve, new org.bukkit.util.Vector());
        return slot;
    }

    private static boolean sees(Player player, Item item) {
        Location feet = player.getLocation();
        Location at = item.getLocation();
        if (!UseReach.reaches(at.getX() - feet.getX(), at.getY() - feet.getY(), at.getZ() - feet.getZ(),
                player.getWidth(), player.getHeight())) return false;
        Location eye = player.getEyeLocation();
        org.bukkit.util.Vector way = at.add(0.0, item.getHeight(), 0.0).toVector().subtract(eye.toVector());
        double far = way.length();
        return far < 1.0e-3 || player.getWorld().rayTraceBlocks(eye, way, far,
                org.bukkit.FluidCollisionMode.NEVER, true, block -> block.getType() != Material.BARRIER) == null;
    }

    /**
     * Moves an item from the ground into its hotbar slot, a gun together with its reserve ammo.
     *
     * @return the slot it is in, -1 when it stays on the ground
     */
    private int takeUp(Player player, Item item) {
        ItemStack stack = item.getItemStack();
        String id = isDefuseKit(stack) ? "DEFUSE_KIT" : giver.readKitIdentity(stack);
        GrenadeKind nade = GrenadeKind.of(id);
        int amount = stack.getAmount();
        if (nade.isNade()) {
            amount = Math.min(amount, LoadoutSlotPolicy.grenadeRoom(
                    nade, carriedNades(player, nade), carriedNades(player, null)));
        }
        if (amount <= 0) return -1;
        ItemStack taken = stack.clone();
        taken.setAmount(amount);
        LoadoutSlotPolicy.OccupancySlot kind = classifyStack(stack);
        int slot = HotbarSlots.put(player.getInventory(), taken, HotbarSlots.placeFor(player.getInventory(), id, giver::readKitIdentity),
                kind == LoadoutSlotPolicy.OccupancySlot.PRIMARY || kind == LoadoutSlotPolicy.OccupancySlot.SECONDARY);
        if (slot < 0) return -1;
        Integer reserve = item.getPersistentDataContainer().get(reserveKey, PersistentDataType.INTEGER);
        if (reserve != null && reserve > 0) giver.giveReserve(player, stack, reserve);
        player.playPickupItemAnimation(item, amount);
        if (isC4(stack) && bombs != null) {
            RoomSession session = activeSession(player);
            if (session != null) bombs.confirmPickup(session, player.getUniqueId());
        }
        if (amount < stack.getAmount()) {
            ItemStack rest = stack.clone();
            rest.setAmount(stack.getAmount() - amount);
            item.setItemStack(rest);
            return slot;
        }
        drops.remove(item.getUniqueId());
        item.remove();
        return slot;
    }

    /** Where the carrier last stood on the ground: the C4 comes back there when it is out of reach. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCarrierMove(org.bukkit.event.player.PlayerMoveEvent event) {
        if (bombs == null || !event.hasChangedBlock()) return;
        Player player = event.getPlayer();
        RoomSession session = activeSession(player);
        if (session == null || !standsSafely(player) || !bombs.isCarrier(session, player.getUniqueId())) return;
        lastHeldC4.put(session.id(), event.getTo().clone());
    }

    @SuppressWarnings("deprecation")
    private static boolean standsSafely(Player player) {
        return player.isOnGround() && !player.isInLava();
    }

    /** The C4 cannot burn or despawn, and returns from the void, from lava and from outside the map. */
    private void guardC4(Item c4, RoomSession session, Location fallback) {
        c4.setInvulnerable(true);
        c4.setUnlimitedLifetime(true);
        c4.setCanMobPickup(false);
        var bounds = cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(session.def().boundsSpec());
        Location start = fallback.clone();
        c4.getScheduler().runAtFixedRate(plugin, task -> {
            Location at = c4.getLocation();
            boolean outside = bounds.map(boundary -> !boundary.contains(at)).orElse(false);
            if (!outside && !c4.isInLava() && at.getY() >= at.getWorld().getMinHeight()) return;
            Location back = lastHeldC4.getOrDefault(session.id(), start).clone().add(0.0, 0.25, 0.0);
            c4.setVelocity(new org.bukkit.util.Vector());
            c4.teleportAsync(back);
        }, null, 5L, 5L);
    }

    private void rememberReserve(Item item, int rounds) {
        if (rounds > 0) item.getPersistentDataContainer().set(reserveKey, PersistentDataType.INTEGER, rounds);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onContainerClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        int key = event.getHotbarButton();
        boolean ofOffHand = event.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND;
        if (isTransitionLocked(player) || mustStayPut(player, event.getCursor()) || mustStayPut(player, event.getCurrentItem())
                || key >= 0 && mustStayPut(player, player.getInventory().getItem(key))
                || ofOffHand && mustStayPut(player, player.getInventory().getItemInOffHand())) {
            event.setCancelled(true);
            return;
        }
        if (activeSession(player) == null) return;
        int topSize = event.getView().getTopInventory().getSize();
        boolean targetsTop = event.getRawSlot() >= 0 && event.getRawSlot() < topSize;
        boolean shiftToTop = event.isShiftClick() && event.getRawSlot() >= topSize;
        ItemStack moving = event.getCursor();
        if (shiftToTop) moving = event.getCurrentItem();
        if ((targetsTop || shiftToTop) && shopType(moving) != null) event.setCancelled(true);
        boolean intoOffHand = ofOffHand ? !isEmpty(event.getCurrentItem())
                : event.getClickedInventory() instanceof org.bukkit.inventory.PlayerInventory
                && event.getSlot() == OFF_HAND && !isEmpty(event.getCursor());
        if (intoOffHand) event.setCancelled(true);
    }

    /** A gun of the match has its slot and nothing else: with F it was in the off hand and the hand was empty. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHands(org.bukkit.event.player.PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        // Out of the off hand into an empty hand it may still come.
        if (isTransitionLocked(player) || activeSession(player) != null && !isEmpty(event.getOffHandItem())) event.setCancelled(true);
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.getType().isAir();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onContainerDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (isTransitionLocked(player) || mustStayPut(player, event.getOldCursor())) {
            event.setCancelled(true);
            return;
        }
        if (activeSession(player) == null) return;
        if (shopType(event.getOldCursor()) == null) return;
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlots().stream().anyMatch(slot -> slot < topSize)
                || event.getInventorySlots().contains(OFF_HAND)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        if (drops.contains(event.getItem().getUniqueId()) || isArenaMarked(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryMove(InventoryMoveItemEvent event) {
        if (isArenaMarked(event.getItem())) event.setCancelled(true);
    }

    private boolean isTransitionLocked(Player player) {
        return lifecycle != null && lifecycle.isTransitioning(player.getUniqueId());
    }

    private boolean isArenaMarked(Item item) {
        return item.getPersistentDataContainer().has(identityKey, PersistentDataType.STRING);
    }

    private boolean isArenaMarked(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(identityKey, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (isC4(event.getItem().getItemStack()) && bombs != null) {
            RoomSession session = activeSession(player);
            if (session != null) bombs.confirmPickup(session, player.getUniqueId());
        }
        drops.remove(event.getItem().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDespawn(ItemDespawnEvent event) {
        drops.remove(event.getEntity().getUniqueId());
    }

    public void cleanupRoom(UUID roomId) {
        lastHeldC4.remove(roomId);
        drops.removeRoom(roomId);
    }

    public void close() {
        drops.removeAll();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        RoomSession session = activeSession(player);
        if (session == null) return;
        event.setKeepInventory(true);
        event.getDrops().clear();
        dropCombatGear(player, session);
    }

    /**
     * What a dead player leaves behind: best gun, grenades, defuse kit and the C4.
     *
     * @return true when the C4 was dropped
     */
    private boolean dropCombatGear(Player player, RoomSession session) {
        boolean holdsC4 = slotOfC4(player) >= 0;
        boolean carriesPrimary = false;
        for (int i = 0; i < 36 && !carriesPrimary; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            String id = "gun".equals(shopType(stack)) ? giver.readKitIdentity(stack) : null;
            carriesPrimary = id != null && shop.slotFor(id) == LoadoutSlot.PRIMARY;
        }
        List<DeathDropPolicy.Grenade> grenades = new ArrayList<>();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            String type = shopType(stack);
            if (type == null) continue;
            String id = giver.readKitIdentity(stack);
            if (GrenadeKind.of(id).isNade()) {
                grenades.add(new DeathDropPolicy.Grenade(i, shop.find(id).map(ShopEntry::price).orElse(0),
                        i == player.getInventory().getHeldItemSlot()));
            }
            LoadoutSlot slot = id == null ? null : shop.slotFor(id);
            if (!DeathDropPolicy.shouldDrop(type, slot, carriesPrimary) && !isC4(stack)) continue;
            spawnDeathDrop(player, session, stack, type);
            player.getInventory().setItem(i, null);
        }
        int rule = session.def().rules().value(cn.yaoguang.csgoarena.domain.RoomRule.DEATH_GRENADES);
        for (DeathDropPolicy.Grenade grenade : DeathDropPolicy.grenades(rule, grenades)) {
            ItemStack one = player.getInventory().getItem(grenade.slot()).clone();
            int many = rule == 0 ? one.getAmount() : 1;
            one.setAmount(1);
            for (int i = 0; i < many; i++) spawnDeathDrop(player, session, one, "throwable");
        }
        for (DeathDropPolicy.Grenade gone : grenades) player.getInventory().setItem(gone.slot(), null);
        ItemStack offhand = player.getInventory().getItemInOffHand();
        String offType = shopType(offhand);
        if (offType != null) {
            String id = giver.readKitIdentity(offhand);
            LoadoutSlot slot = id == null ? null : shop.slotFor(id);
            if (DeathDropPolicy.shouldDrop(offType, slot, carriesPrimary) || isC4(offhand)) {
                spawnDeathDrop(player, session, offhand, offType);
                player.getInventory().setItemInOffHand(null);
            }
        }
        return dropCarriedC4OnDeath(player, session, holdsC4);
    }

    /**
     * The player leaves the fight (disconnect or /csgo leave). Whoever leaves a live
     * round alive leaves the same things behind as a dead player; otherwise only the C4.
     *
     * @return true when the C4 was dropped
     */
    public boolean dropOnLeave(Player player, RoomSession session, Location at) {
        if (player == null || session == null) return false;
        var round = session.match().flatMap(match -> match.currentRound()).orElse(null);
        boolean fighting = activeSession(player) == session && round != null
                && round.phase() == cn.yaoguang.csgoarena.domain.RoundPhase.LIVE
                && session.isAlive(round.id(), player.getUniqueId());
        if (!fighting || player.isDead()) return dropCarrierC4OnDisconnect(player, session, at);
        return dropCombatGear(player, session);
    }

    /** Disconnect: drop the carried C4 at the quit location and register it for pickup/cleanup. */
    public boolean dropCarrierC4OnDisconnect(Player player, RoomSession session, Location at) {
        if (player == null || session == null || bombs == null || !bombs.isCarrier(session, player.getUniqueId())) {
            return false;
        }
        int slot = slotOfC4(player);
        if (slot < 0) {
            passC4On(player, session);
            return false;
        }
        Location dropAt = at != null ? at : player.getLocation();
        spawnDrop(player.getWorld(), dropAt, session, player.getInventory().getItem(slot), "throwable", "DISCONNECT_DROP", 0, new org.bukkit.util.Vector());
        player.getInventory().setItem(slot, null);
        bombs.onCarrierDrop(session, player.getUniqueId(),
                dropAt.getWorld().getName(), dropAt.getX(), dropAt.getY(), dropAt.getZ());
        return true;
    }

    /** The carrier is not at the keyboard. They do not take it up again before they do something. On their thread. */
    public boolean dropOfIdle(Player player, RoomSession session) {
        return player.isOnline() && !player.isDead() && dropCarrierC4OnDisconnect(player, session, player.getLocation());
    }

    /** Where the C4 of the match is in the inventory, -1 without one. One that is the player's own does not count. */
    private int slotOfC4(Player player) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isC4(contents[i]) && giver.isArenaKitItem(contents[i])) return i;
        }
        return -1;
    }

    /** The carrier is chosen before he gets the C4. When he goes in between, it can lie nowhere: somebody else gets it. */
    private void passC4On(Player player, RoomSession session) {
        if (plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena) arena.getCoordinator().passC4On(session, player.getUniqueId());
    }

    /** The C4 always drops on the carrier's death, wherever it sits in the inventory. */
    private boolean dropCarriedC4OnDeath(Player player, RoomSession session, boolean held) {
        if (bombs == null || !bombs.isCarrier(session, player.getUniqueId())) return false;
        if (!held) {
            passC4On(player, session);
            return false;
        }
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (!isC4(contents[i])) continue;
            spawnDeathDrop(player, session, contents[i], "throwable");
            player.getInventory().setItem(i, null);
            break;
        }
        Location deathAt = player.getLocation();
        bombs.onCarrierDrop(session, player.getUniqueId(),
                deathAt.getWorld().getName(), deathAt.getX(), deathAt.getY(), deathAt.getZ());
        return true;
    }

    /** Shop replace-on-buy: drop the displaced kit at the buyer's feet and index it. */
    public void dropBuyReplace(Player player, ItemStack stack, int reserve) {
        if (player == null || stack == null) return;
        RoomSession session = activeSession(player);
        if (session == null) return;
        String type = shopType(stack);
        if (type == null) type = "gun";
        spawnDrop(player.getWorld(), hip(player), session, stack, type, "BUY_REPLACE", reserve, new org.bukkit.util.Vector());
    }

    private void spawnDeathDrop(Player player, RoomSession session, ItemStack stack, String type) {
        spawnDrop(player.getWorld(), hip(player), session, stack, type, "DEATH_DROP",
                giver.takeReserve(player, stack), giver.movement(player));
    }

    /** Where a hand lets go of it, not between the feet: on the ground nothing flies. */
    private static Location hip(Player player) {
        return player.getLocation().add(0.0, player.getHeight() * 0.5, 0.0);
    }

    private void spawnDrop(World world, Location at, RoomSession session, ItemStack stack, String type,
                           String reason, int reserve, org.bukkit.util.Vector moved) {
        if (world == null || at == null || stack == null) return;
        Item dropped = world.dropItem(at, stack.clone());
        dropped.getPersistentDataContainer().set(reasonKey, PersistentDataType.STRING, reason);
        dropped.getPersistentDataContainer().set(identityKey, PersistentDataType.STRING, UUID.randomUUID().toString());
        dropped.setPersistent(false);
        rememberReserve(dropped, reserve);
        org.bukkit.util.Vector look = at.getDirection();
        int index = "DEATH_DROP".equals(reason) || "DISCONNECT_DROP".equals(reason)
                ? drops.size() : 0;
        applyToss(dropped, look, index, moved);
        // It takes the place of the other one.
        if (SWAP.equals(reason)) dropped.setVelocity(new org.bukkit.util.Vector(0.0, 0.1, 0.0));
        drops.put(dropped, session, type);
        if (isC4(stack) && bombs != null) {
            bombs.bindDropEntity(session, dropped);
            guardC4(dropped, session, at);
        }
    }

    private static void applyToss(Item dropped, org.bukkit.util.Vector look, int scatterIndex, org.bukkit.util.Vector moved) {
        if (dropped == null || look == null) return;
        double[] vel = scatterIndex < 0
                ? DropTossPolicy.playerToss(look.getX(), look.getY(), look.getZ())
                : DropTossPolicy.groundToss(look.getX(), look.getY(), look.getZ(), scatterIndex);
        vel = DropTossPolicy.carried(vel, moved.getX(), moved.getY(), moved.getZ());
        dropped.setVelocity(new org.bukkit.util.Vector(vel[0], vel[1], vel[2]));
        dropped.setPickupDelay(DropTossPolicy.PICKUP_DELAY_TICKS);
    }

    private boolean shouldGatePickup(Item item) {
        if (item == null) return false;
        if (drops.contains(item.getUniqueId())) return true;
        ItemStack stack = item.getItemStack();
        return isDefuseKit(stack) || giver.isArenaKitItem(stack);
    }

    private boolean allowPickup(Player player, Item item) {
        return mayTake(player, item) && hasRoom(player, item.getItemStack());
    }

    /** Whether this item is for this player at all. */
    private boolean mayTake(Player player, Item item) {
        RoomSession session = activeSession(player);
        if (session == null) return false;
        DropIndex.Entry entry = drops.get(item.getUniqueId());
        if (entry != null && entry.session != session) return false;
        var participant = session.participant(player.getUniqueId()).orElse(null);
        if (participant == null || participant.disconnected() || player.isDead()) return false;
        ItemStack stack = item.getItemStack();
        // C4 authority: only an alive T of the live round may pick the bomb up.
        if (isC4(stack) && (bombs == null || !bombs.canPickup(session, player.getUniqueId()) || idle(player))) {
            return false;
        }
        return !isDefuseKit(stack) || DefuseKitPolicy.canHold(participant.team());
    }

    /** Who has done nothing in this round would only take back what fell from their hands. */
    private boolean idle(Player player) {
        return plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena && arena.getIdleWatch().idle(player.getUniqueId());
    }

    private boolean hasRoom(Player player, ItemStack stack) {
        LoadoutSlotPolicy.OccupancySlot incoming = classifyStack(stack);
        if (incoming == null) return true;
        GrenadeKind nade = GrenadeKind.of(giver.readKitIdentity(stack));
        if (nade.isNade()) {
            return LoadoutSlotPolicy.grenadeRoom(nade, carriedNades(player, nade), carriedNades(player, null)) > 0;
        }
        return LoadoutSlotPolicy.canPick(occupiedSlots(player), incoming);
    }

    /** Grenades of one kind the player carries, or of every kind when {@code kind} is null. */
    private int carriedNades(Player player, GrenadeKind kind) {
        int count = 0;
        for (ItemStack held : player.getInventory().getContents()) {
            if (held == null || held.getType().isAir()) continue;
            GrenadeKind heldKind = GrenadeKind.of(giver.readKitIdentity(held));
            if (!heldKind.isNade() || (kind != null && heldKind != kind)) continue;
            count += held.getAmount();
        }
        return count;
    }

    private EnumSet<LoadoutSlotPolicy.OccupancySlot> occupiedSlots(Player player) {
        EnumSet<LoadoutSlotPolicy.OccupancySlot> occupied =
                EnumSet.noneOf(LoadoutSlotPolicy.OccupancySlot.class);
        for (ItemStack held : player.getInventory().getContents()) {
            LoadoutSlotPolicy.OccupancySlot slot = classifyStack(held);
            if (slot != null) occupied.add(slot);
        }
        return occupied;
    }

    private LoadoutSlotPolicy.OccupancySlot classifyStack(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        return LoadoutSlotPolicy.classify(
                giver.readKitIdentity(item), giver.readProxyType(item), isDefuseKit(item));
    }

    private boolean isDefuseKit(ItemStack item) {
        if (item == null || item.getType() != Material.SHEARS || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer()
                .has(new NamespacedKey(plugin, "defuse_kit"), PersistentDataType.BYTE);
    }

    private String shopType(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        if (isDefuseKit(item)) return "defuse";
        String id = giver.readKitIdentity(item);
        if (id != null && shop.slotFor(id) == LoadoutSlot.MELEE) return "melee";
        String proxy = giver.readProxyType(item);
        if ("melee".equals(proxy)) return "melee";
        if ("throwable".equals(proxy)) return "throwable";
        if ("gun".equals(proxy)) return "gun";
        return null;
    }

    private RoomSession activeSession(Player player) { return activeSession(player.getUniqueId()); }
    private RoomSession activeSession(UUID id) {
        RoomSession session = rooms.findByPlayer(id).orElse(null);
        if (session == null || (session.state() != RoomState.LIVE && session.state() != RoomState.ROUND_END)) return null;
        return session;
    }

    private final class DropIndex {
        private final Map<UUID, Entry> values = new java.util.concurrent.ConcurrentHashMap<>();
        void put(Item item, RoomSession session, String type) { values.put(item.getUniqueId(), new Entry(item, session.id(), session, type)); }
        int size() { return values.size(); }
        Entry get(UUID id) { return values.get(id); }
        boolean contains(UUID id) { return values.containsKey(id); }
        void remove(UUID id) { values.remove(id); }
        /** Wherever it lies: a gun thrown over the border of the map belongs to the round just the same. */
        void removeRoom(UUID roomId) {
            values.values().removeIf(entry -> {
                if (!entry.roomId.equals(roomId)) return false;
                removeEntity(entry.item);
                return true;
            });
        }
        void removeAll() {
            values.values().forEach(entry -> removeEntity(entry.item));
            values.clear();
        }
        /** Match items are never saved with the world: a stopping server needs no clean-up. */
        private void removeEntity(Item item) {
            if (item != null && plugin.isEnabled() && item.isValid()) item.getScheduler().run(plugin, task -> item.remove(), null);
        }
        record Entry(Item item, UUID roomId, RoomSession session, String type) {}
    }
}
