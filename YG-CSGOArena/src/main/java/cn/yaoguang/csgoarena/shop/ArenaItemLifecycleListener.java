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

    private final Plugin plugin;
    private final RoomRegistry rooms;
    private final WeaponShop shop;
    private final WeaponGiverPort giver;
    private final DropIndex drops = new DropIndex();
    private final NamespacedKey reasonKey;
    private final NamespacedKey identityKey;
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
    }

    private boolean isC4(ItemStack item) {
        return item != null && C4_THROWABLE_ID.equals(giver.readThrowableId(item));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isTransitionLocked(event.getPlayer())) {
            event.setCancelled(true);
            return;
        }
        RoomSession session = activeSession(event.getPlayer());
        if (session == null) return;
        ItemStack stack = event.getItemDrop().getItemStack();
        String type = shopType(stack);
        if (type == null) return;
        if ("melee".equals(type)) {
            event.setCancelled(true);
            return;
        }
        event.getItemDrop().getPersistentDataContainer().set(reasonKey, PersistentDataType.STRING, "PLAYER_DROP");
        event.getItemDrop().getPersistentDataContainer().set(identityKey, PersistentDataType.STRING, UUID.randomUUID().toString());
        applyToss(event.getItemDrop(), event.getPlayer().getLocation().getDirection(), -1);
        drops.put(event.getItemDrop(), session, type);
        if (isC4(stack) && bombs != null) {
            Location dropAt = event.getItemDrop().getLocation();
            bombs.onCarrierDrop(session, event.getPlayer().getUniqueId(),
                    dropAt.getWorld().getName(), dropAt.getX(), dropAt.getY(), dropAt.getZ());
            bombs.bindDropEntity(session.id(), event.getItemDrop().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(PlayerAttemptPickupItemEvent event) {
        if (isTransitionLocked(event.getPlayer())) {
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
        if (isTransitionLocked(player)) {
            event.setCancelled(true);
            return;
        }
        if (!shouldGatePickup(event.getItem())) return;
        if (!allowPickup(player, event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onContainerClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (isTransitionLocked(player)) {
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
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onContainerDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (isTransitionLocked(player)) {
            event.setCancelled(true);
            return;
        }
        if (activeSession(player) == null) return;
        if (shopType(event.getOldCursor()) == null) return;
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlots().stream().anyMatch(slot -> slot < topSize)) event.setCancelled(true);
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
        String spec = rooms.find(roomId).map(session -> session.def().boundsSpec()).orElse("");
        cleanupRoom(roomId, spec);
    }

    public void cleanupRoom(UUID roomId, String boundsSpec) {
        drops.removeRoom(roomId, boundsSpec);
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
        boolean carriesPrimary = false;
        for (int i = 0; i < 36 && !carriesPrimary; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            String id = "gun".equals(shopType(stack)) ? giver.readKitIdentity(stack) : null;
            carriesPrimary = id != null && shop.slotFor(id) == LoadoutSlot.PRIMARY;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            String type = shopType(stack);
            if (type == null) continue;
            String id = giver.readKitIdentity(stack);
            LoadoutSlot slot = id == null ? null : shop.slotFor(id);
            if (!DeathDropPolicy.shouldDrop(type, slot, carriesPrimary) && !isC4(stack)) continue;
            spawnDeathDrop(player, session, stack, type);
            player.getInventory().setItem(i, null);
        }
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
        dropCarriedC4OnDeath(player, session);
    }

    /** Disconnect: drop the carried C4 at the quit location and register it for pickup/cleanup. */
    public boolean dropCarrierC4OnDisconnect(Player player, RoomSession session, Location at) {
        if (player == null || session == null || bombs == null || !bombs.isCarrier(session, player.getUniqueId())) {
            return false;
        }
        Location dropAt = at != null ? at : player.getLocation();
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (!isC4(contents[i])) continue;
            spawnDrop(player.getWorld(), dropAt, session, contents[i], "throwable", "DISCONNECT_DROP");
            player.getInventory().setItem(i, null);
            break;
        }
        bombs.onCarrierDrop(session, player.getUniqueId(),
                dropAt.getWorld().getName(), dropAt.getX(), dropAt.getY(), dropAt.getZ());
        return true;
    }

    /** The C4 always drops on the carrier's death, wherever it sits in the inventory. */
    private void dropCarriedC4OnDeath(Player player, RoomSession session) {
        if (bombs == null || !bombs.isCarrier(session, player.getUniqueId())) return;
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
    }

    /** Shop replace-on-buy: drop the displaced kit at the buyer's feet and index it. */
    public void dropBuyReplace(Player player, ItemStack stack) {
        if (player == null || stack == null) return;
        RoomSession session = activeSession(player);
        if (session == null) return;
        String type = shopType(stack);
        if (type == null) type = "gun";
        spawnDrop(player.getWorld(), player.getLocation(), session, stack, type, "BUY_REPLACE");
    }

    private void spawnDeathDrop(Player player, RoomSession session, ItemStack stack, String type) {
        spawnDrop(player.getWorld(), player.getLocation(), session, stack, type, "DEATH_DROP");
    }

    private void spawnDrop(World world, Location at, RoomSession session, ItemStack stack, String type, String reason) {
        if (world == null || at == null || stack == null) return;
        Item dropped = world.dropItem(at, stack.clone());
        dropped.getPersistentDataContainer().set(reasonKey, PersistentDataType.STRING, reason);
        dropped.getPersistentDataContainer().set(identityKey, PersistentDataType.STRING, UUID.randomUUID().toString());
        org.bukkit.util.Vector look = at.getDirection();
        int index = "DEATH_DROP".equals(reason) || "DISCONNECT_DROP".equals(reason)
                ? drops.size() : 0;
        applyToss(dropped, look, index);
        drops.put(dropped, session, type);
        if (isC4(stack) && bombs != null) {
            bombs.bindDropEntity(session.id(), dropped.getUniqueId());
        }
    }

    private static void applyToss(Item dropped, org.bukkit.util.Vector look, int scatterIndex) {
        if (dropped == null || look == null) return;
        double[] vel = scatterIndex < 0
                ? DropTossPolicy.playerToss(look.getX(), look.getY(), look.getZ())
                : DropTossPolicy.groundToss(look.getX(), look.getY(), look.getZ(), scatterIndex);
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
        RoomSession session = activeSession(player);
        if (session == null) return false;
        DropIndex.Entry entry = drops.get(item.getUniqueId());
        if (entry != null && entry.session != session) return false;
        var participant = session.participant(player.getUniqueId()).orElse(null);
        if (participant == null || participant.disconnected() || player.isDead()) return false;
        ItemStack stack = item.getItemStack();
        // C4 authority: only an alive T of the live round may pick the bomb up.
        if (isC4(stack) && (bombs == null || !bombs.canPickup(session, player.getUniqueId()))) {
            return false;
        }
        if (isDefuseKit(stack) && !DefuseKitPolicy.canHold(participant.team())) return false;
        LoadoutSlotPolicy.OccupancySlot incoming = classifyStack(stack);
        if (incoming == null) return true;
        GrenadeKind nade = GrenadeKind.of(giver.readKitIdentity(stack));
        if (nade.isNade()) {
            return LoadoutSlotPolicy.canPickGrenade(nade, carriedNades(player, nade),
                    carriedNades(player, null), stack.getAmount());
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
        void removeRoom(UUID roomId, String boundsSpec) {
            values.entrySet().removeIf(entry -> {
                if (!entry.getValue().roomId.equals(roomId)) return false;
                Entry tracked = entry.getValue();
                String spec = (boundsSpec != null && !boundsSpec.isBlank())
                        ? boundsSpec
                        : (tracked.session != null ? tracked.session.def().boundsSpec() : "");
                removeEntityIfInsideBounds(tracked, spec);
                return true;
            });
        }
        void removeAll() {
            values.values().forEach(entry -> removeEntity(entry.item));
            values.clear();
        }
        private void removeEntityIfInsideBounds(Entry entry, String boundsSpec) {
            Item item = entry.item;
            if (item == null || !item.isValid()) return;
            UUID roomId = entry.roomId;
            item.getScheduler().run(plugin, task -> {
                if (!item.isValid()) return;
                var loc = item.getLocation();
                var world = loc.getWorld();
                String worldName = world == null ? null : world.getName();
                if (ArenaDropCleanupPolicy.shouldRemove(
                        roomId, entry.roomId, worldName, loc.getX(), loc.getY(), loc.getZ(),
                        boundsSpec, true)) {
                    item.remove();
                }
            }, null);
        }
        private void removeEntity(Item item) {
            if (item != null && item.isValid()) item.getScheduler().run(plugin, task -> item.remove(), null);
        }
        record Entry(Item item, UUID roomId, RoomSession session, String type) {}
    }
}
