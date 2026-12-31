package cn.yaoguang.csgoarena.port;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Port for giving TACZ proxy weapon items to players.
 *
 * <p>Arena defines this interface; Bridge registers an implementation
 * via {@code ServicesManager} so Arena never directly depends on Bridge classes.
 */
public interface WeaponGiverPort {

    enum MutationResult { SUCCESS, NO_SPACE, INVALID_ITEM, PLAYER_UNAVAILABLE }

    /**
     * Gives a TACZ gun to {@code player} (added to inventory).
     * Dispatches to the player's EntityScheduler thread.
     *
     * @param player target player
     * @param gunId  TACZ gun resource ID, e.g. {@code "cs2guns:ak47_red"}
     */
    MutationResult giveGun(Player player, String gunId);

    default MutationResult giveGun(Player player, String gunId, int hotbarSlot) {
        return giveGun(player, gunId);
    }

    /**
     * Gives a TACZ melee weapon (knife / blade) to {@code player}.
     *
     * @param meleeId TACZ melee resource ID. CS2 knives are guns — use {@link #giveGun}.
     */
    MutationResult giveMelee(Player player, String meleeId);

    default MutationResult giveThrowable(Player player, String throwableId) { return MutationResult.INVALID_ITEM; }

    default MutationResult giveThrowable(Player player, String throwableId, int hotbarSlot) {
        return giveThrowable(player, throwableId);
    }

    /**
     * Refills magazine and reserve ammo on Arena kit guns. Bridge implements
     * the body; the default is a no-op so Arena can call it at keep-loadout.
     */
    default void refillKitAmmo(Player player) {
    }

    /**
     * CS2 reset: fill each kit magazine, then replace every reserve ammo stack
     * with exactly magazine × 2 (shared ammo ids are summed). Surplus is removed.
     */
    default void normalizeKitAmmo(Player player) {
        refillKitAmmo(player);
    }

    /**
     * Takes the reserve ammo that belongs to this gun out of the player's inventory,
     * so that it can leave together with the gun.
     *
     * @return the number of rounds taken
     */
    default int takeReserve(Player player, ItemStack gun) {
        return 0;
    }

    /** Gives a picked-up gun its reserve ammo back. */
    default void giveReserve(Player player, ItemStack gun, int rounds) {
    }

    /** The match has put another weapon into the player's hand; a gun needs its time to be ready. */
    default void noteWeaponSwitch(Player player, ItemStack next) {
    }

    /** Blocks per tick the player moves right now; the server's own velocity stays zero for somebody who walks. */
    default org.bukkit.util.Vector movement(Player player) {
        return new org.bukkit.util.Vector();
    }

    /** A gun with a full magazine and all of its reserve: it can be given back to the shop. */
    default boolean isUnused(Player player, ItemStack gun) {
        return true;
    }

    /**
     * Match inventory hygiene: drop anything that is not an Arena kit item
     * (shop opener / defuse kit are re-applied by Arena after this).
     */
    default void sweepNonKitItems(Player player) {
    }

    /**
     * Removes only Arena-issued TACZ kit items from the entire inventory.
     *
     * <p>The historical method name is retained for binary/source compatibility;
     * implementations must use {@link #isArenaKitItem(ItemStack)} rather than
     * deleting every TACZ proxy owned by the player.
     */
    void clearTaczItems(Player player);

    /** PDC namespace/key written on Arena-issued kit items only (not workbench crafts). */
    String ARENA_KIT_NAMESPACE = "yg_arena";
    String ARENA_KIT_KEY = "kit";
    String ARENA_ARMOR_KEY = "armor";
    String ARMOR_VEST = "vest";
    String ARMOR_HELMET = "helmet";

    default boolean isArenaKitItem(ItemStack item) {
        return false;
    }

    /** Removes only PDC-tagged Arena kit items from storage, armor, and offhand. */
    default void clearArenaKitItems(Player player) {
        if (player == null || !player.isOnline()) return;
        var inv = player.getInventory();
        ItemStack[] contents = inv.getContents();
        if (contents != null) {
            boolean changed = false;
            for (int i = 0; i < contents.length; i++) {
                if (isArenaKitItem(contents[i])) {
                    contents[i] = null;
                    changed = true;
                }
            }
            if (changed) inv.setContents(contents);
        }
        ItemStack[] armor = inv.getArmorContents();
        if (armor != null) {
            boolean changed = false;
            for (int i = 0; i < armor.length; i++) {
                if (isArenaKitItem(armor[i])) {
                    armor[i] = null;
                    changed = true;
                }
            }
            if (changed) inv.setArmorContents(armor);
        }
        if (isArenaKitItem(inv.getItemInOffHand())) inv.setItemInOffHand(null);
    }

    /**
     * Extracts the TACZ gun ID from an {@link org.bukkit.inventory.ItemStack},
     * or returns {@code null} if the item is not a proxy gun.
     *
     * <p>Bridge overrides this to read the {@code GunId} from {@code custom_data}.
     * Used by {@link cn.yaoguang.csgoarena.economy.EconomyEventHandler} to
     * determine the weapon category for kill bonuses without importing Bridge classes.
     */
    default String extractGunId(org.bukkit.inventory.ItemStack item) {
        return null;
    }

    default String readProxyType(org.bukkit.inventory.ItemStack item) { return null; }
    default String readMeleeId(org.bukkit.inventory.ItemStack item) { return null; }
    default String readThrowableId(org.bukkit.inventory.ItemStack item) { return null; }

    /**
     * TACZ identity of an Arena kit item: gun id, melee id, or throwable id.
     * CS2 knives are registered as guns ({@code cs2knife:...}), so gun id wins.
     */
    default String readKitIdentity(ItemStack item) {
        String gun = extractGunId(item);
        if (gun != null && !gun.isBlank()) return gun;
        String melee = readMeleeId(item);
        if (melee != null && !melee.isBlank()) return melee;
        String throwable = readThrowableId(item);
        return throwable == null || throwable.isBlank() ? null : throwable;
    }

    /** Removes Arena kit items that match {@code test}. Returns how many stacks were cleared. */
    default int removeArenaKitMatching(Player player, java.util.function.Predicate<ItemStack> test) {
        if (player == null || !player.isOnline() || test == null) return 0;
        var inv = player.getInventory();
        int removed = 0;
        ItemStack[] contents = inv.getContents();
        if (contents != null) {
            boolean changed = false;
            for (int i = 0; i < contents.length; i++) {
                ItemStack item = contents[i];
                if (item != null && isArenaKitItem(item) && test.test(item)) {
                    contents[i] = null;
                    changed = true;
                    removed++;
                }
            }
            if (changed) inv.setContents(contents);
        }
        if (isArenaKitItem(inv.getItemInOffHand()) && test.test(inv.getItemInOffHand())) {
            inv.setItemInOffHand(null);
            removed++;
        }
        return removed;
    }
}
