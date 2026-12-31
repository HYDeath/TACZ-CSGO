package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Manages player equipment at round boundaries. */
public final class LoadoutManager {
    private final Plugin plugin;
    private final WeaponShop shop;
    private final WeaponGiverPort giver;
    private final ConcurrentHashMap<UUID, Long> generations = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    public LoadoutManager(Plugin plugin, WeaponShop shop, WeaponGiverPort giver) {
        this.plugin = plugin;
        this.shop = shop;
        this.giver = giver;
    }

    /** Clears and grants exactly one generation of the default loadout on the entity thread. */
    public void resetLoadout(Player player, Team team, MatchRules rules) {
        long generation = sequence.incrementAndGet();
        generations.put(player.getUniqueId(), generation);
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline() || generations.getOrDefault(player.getUniqueId(), -1L) != generation) return;
            applyDefaultLoadout(player, team, rules);
        }, null);
    }

    /** Caller must already be on the player's entity scheduler. */
    public void resetLoadoutNow(Player player, Team team, MatchRules rules) {
        long generation = sequence.incrementAndGet();
        generations.put(player.getUniqueId(), generation);
        if (!player.isOnline()) return;
        applyDefaultLoadout(player, team, rules);
    }

    /** Survivor of the last round: keep guns and armor, refresh shop opener, strip leftover C4, never without a pistol. */
    public void keepLoadout(Player player, Team team, MatchRules rules) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            keepLoadoutNow(player, team, rules);
        }, null);
    }

    /** Caller must already be on the player's entity scheduler. */
    public void keepLoadoutNow(Player player, Team team, MatchRules rules) {
        if (handsOverHisThings(player)) return;
        giver.removeArenaKitMatching(player, item ->
                ArenaItemLifecycleListener.C4_THROWABLE_ID.equals(giver.readThrowableId(item)));
        sweepNonKit(player);
        if (!DefuseKitPolicy.shouldKeep(team)) stripDefuseKits(player);
        giver.normalizeKitAmmo(player);
        // Not through the shop, so there is nothing to give back for money.
        if (RoundLoadoutPolicy.needsPistol(rules, carried(player))) {
            giver.giveGun(player, shop.defaultPistol(team), HotbarSlots.SECONDARY);
        }
        giveFreeArmor(player, rules);
        giveShopItem(player);
    }

    /** Whoever has the match client buys with its key: there the item would only take the place of a grenade. */
    private void giveShopItem(Player player) {
        ShopOpenItem.remove(player, plugin);
        var client = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena ? arena.getArenaClientPort() : null;
        if (!shop.shopOpenEnabled() || client != null && client.hasMatchClient(player)) return;
        ShopOpenItem.give(player, plugin, shop.shopOpenSlot(), shop.createShopOpenItem());
    }

    private Set<LoadoutSlotPolicy.OccupancySlot> carried(Player player) {
        Set<LoadoutSlotPolicy.OccupancySlot> carried = EnumSet.noneOf(LoadoutSlotPolicy.OccupancySlot.class);
        for (ItemStack item : player.getInventory().getContents()) note(carried, item);
        note(carried, player.getItemOnCursor());
        return carried;
    }

    private void note(Set<LoadoutSlotPolicy.OccupancySlot> carried, ItemStack item) {
        if (item == null || item.getType().isAir()) return;
        LoadoutSlotPolicy.OccupancySlot slot = LoadoutSlotPolicy.classify(
                giver.readKitIdentity(item), giver.readProxyType(item), ArenaMatchInventory.isDefuseKit(item, plugin));
        if (slot != null) carried.add(slot);
    }

    private void stripDefuseKits(Player player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (ArenaMatchInventory.isDefuseKit(inv.getItem(i), plugin)) inv.setItem(i, null);
        }
        if (ArenaMatchInventory.isDefuseKit(inv.getItemInOffHand(), plugin)) {
            inv.setItemInOffHand(null);
        }
    }

    private void sweepNonKit(Player player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (ArenaMatchInventory.keep(item, giver, plugin)) continue;
            inv.setItem(i, null);
        }
        ItemStack[] armor = inv.getArmorContents();
        if (armor != null) {
            boolean changed = false;
            for (int i = 0; i < armor.length; i++) {
                if (ArenaMatchInventory.keep(armor[i], giver, plugin)) continue;
                armor[i] = null;
                changed = true;
            }
            if (changed) inv.setArmorContents(armor);
        }
        if (!ArenaMatchInventory.keep(inv.getItemInOffHand(), giver, plugin)) {
            inv.setItemInOffHand(null);
        }
    }

    /** His own things are being put away or given back: a kit would wipe them or end up among them. */
    private boolean handsOverHisThings(Player player) {
        var lifecycle = plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena ? arena.getPlayerLifecycle() : null;
        return lifecycle != null && lifecycle.isTransitioning(player.getUniqueId());
    }

    private void applyDefaultLoadout(Player player, Team team, MatchRules rules) {
        if (handsOverHisThings(player)) return;
        giver.clearTaczItems(player);
        stripDefuseKits(player);
        ShopOpenItem.remove(player, plugin);
        player.getInventory().setHelmet(null);
        player.getInventory().setChestplate(null);
        player.getInventory().setLeggings(null);
        player.getInventory().setBoots(null);
        // CS2 knives are TACZ guns (cs2knife:*), not melee proxies.
        giver.giveGun(player, shop.defaultKnife(team), HotbarSlots.MELEE);
        if (WeaponGroupPolicy.startsWithPistol(rules)) giver.giveGun(player, shop.defaultPistol(team), HotbarSlots.SECONDARY);
        giveFreeArmor(player, rules);
        player.getInventory().setHeldItemSlot(HotbarSlots.MELEE);
        giveShopItem(player);
    }

    /** Every round, as mp_free_armor does. */
    private void giveFreeArmor(Player player, MatchRules rules) {
        int free = rules.value(RoomRule.START_ARMOR);
        var inventory = player.getInventory();
        if (free >= 1 && !ArenaArmorItems.isFullVest(inventory.getChestplate())) inventory.setChestplate(ArenaArmorItems.vest(plugin));
        if (free >= 2 && !ArenaArmorItems.isHelmet(inventory.getHelmet())) inventory.setHelmet(ArenaArmorItems.helmet(plugin));
    }

    public void clearLoadout(Player player) {
        invalidate(player.getUniqueId());
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            giver.clearTaczItems(player);
            ShopOpenItem.remove(player, plugin);
        }, null);
    }

    /** Caller must already be on the player's entity scheduler. */
    public void clearLoadoutNow(Player player) {
        invalidate(player.getUniqueId());
        giver.clearTaczItems(player);
        ShopOpenItem.remove(player, plugin);
        stripArenaItems(player);
    }

    private void stripArenaItems(Player player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (ArenaMatchInventory.isArenaItem(inv.getItem(i), giver, plugin)) {
                inv.setItem(i, null);
            }
        }
        ItemStack[] armor = inv.getArmorContents();
        if (armor != null) {
            boolean changed = false;
            for (int i = 0; i < armor.length; i++) {
                if (!ArenaMatchInventory.isArenaItem(armor[i], giver, plugin)) continue;
                armor[i] = null;
                changed = true;
            }
            if (changed) inv.setArmorContents(armor);
        }
        if (ArenaMatchInventory.isArenaItem(inv.getItemInOffHand(), giver, plugin)) {
            inv.setItemInOffHand(null);
        }
        if (ArenaMatchInventory.isArenaItem(player.getItemOnCursor(), giver, plugin)) {
            player.setItemOnCursor(null);
        }
    }

    public void removeShopOpener(Player player) {
        player.getScheduler().run(plugin, task -> {
            if (player.isOnline()) ShopOpenItem.remove(player, plugin);
        }, null);
    }

    public void invalidate(UUID playerId) {
        generations.put(playerId, sequence.incrementAndGet());
    }

    public WeaponGiverPort giver() { return giver; }
}
