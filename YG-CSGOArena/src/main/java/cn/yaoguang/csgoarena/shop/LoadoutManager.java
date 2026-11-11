package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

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
    public void resetLoadout(Player player, Team team) {
        long generation = sequence.incrementAndGet();
        generations.put(player.getUniqueId(), generation);
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline() || generations.getOrDefault(player.getUniqueId(), -1L) != generation) return;
            applyDefaultLoadout(player, team);
        }, null);
    }

    /** Caller must already be on the player's entity scheduler. */
    public void resetLoadoutNow(Player player, Team team) {
        long generation = sequence.incrementAndGet();
        generations.put(player.getUniqueId(), generation);
        if (!player.isOnline()) return;
        applyDefaultLoadout(player, team);
    }

    /** Survivor of the last round: keep guns and armor, refresh shop opener, strip leftover C4. */
    public void keepLoadout(Player player, Team team) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            keepLoadoutNow(player, team);
        }, null);
    }

    /** Caller must already be on the player's entity scheduler. */
    public void keepLoadoutNow(Player player, Team team) {
        giver.removeArenaKitMatching(player, item ->
                ArenaItemLifecycleListener.C4_THROWABLE_ID.equals(giver.readThrowableId(item)));
        sweepNonKit(player);
        if (!DefuseKitPolicy.shouldKeep(team)) stripDefuseKits(player);
        giver.normalizeKitAmmo(player);
        if (shop.shopOpenEnabled()) {
            ShopOpenItem.give(player, plugin, shop.shopOpenSlot(), shop.createShopOpenItem());
        }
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

    private void applyDefaultLoadout(Player player, Team team) {
        giver.clearTaczItems(player);
        stripDefuseKits(player);
        ShopOpenItem.remove(player, plugin);
        player.getInventory().setHelmet(null);
        player.getInventory().setChestplate(null);
        player.getInventory().setLeggings(null);
        player.getInventory().setBoots(null);
        // CS2 knives are TACZ guns (cs2knife:*), not melee proxies.
        giver.giveGun(player, shop.defaultKnife(team), HotbarSlots.MELEE);
        giver.giveGun(player, shop.defaultPistol(team), HotbarSlots.SECONDARY);
        player.getInventory().setHeldItemSlot(HotbarSlots.MELEE);
        if (shop.shopOpenEnabled()) {
            ShopOpenItem.give(player, plugin, shop.shopOpenSlot(), shop.createShopOpenItem());
        }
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
