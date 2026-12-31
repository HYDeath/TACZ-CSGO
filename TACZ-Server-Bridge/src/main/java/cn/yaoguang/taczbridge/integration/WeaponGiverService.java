package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.taczbridge.damage.ZeusDamageRule;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.csgoarena.shop.HotbarSlots;
import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.GunAmmoStore;
import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.item.Silencer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * Bridge implementation of {@link WeaponGiverPort}.
 *
 * <p>Registered to the Bukkit {@code ServicesManager} by {@link TaczBridgePlugin}
 * so that YG-CSGOArena can look it up without a compile-time dependency on Bridge.
 *
 * <p>Gives players vanilla proxy items ({@code minecraft:paper} with
 * {@code minecraft:custom_data}) that the patched TACZ Fabric mod recognises
 * and renders as real guns via the resource-pack CMD override.
 */
public final class WeaponGiverService implements WeaponGiverPort {

    private final TaczBridgePlugin plugin;

    public WeaponGiverService(TaczBridgePlugin plugin) {
        this.plugin = plugin;
    }

    // ── WeaponGiverPort ───────────────────────────────────────────────────────

    @Override
    public MutationResult giveGun(Player player, String gunId) {
        return giveCreatedGun(player, gunId, HotbarSlots.forId(gunId));
    }

    @Override
    public MutationResult giveGun(Player player, String gunId, int hotbarSlot) {
        return giveCreatedGun(player, gunId, hotbarSlot);
    }

    private MutationResult giveCreatedGun(Player player, String gunId, int hotbarSlot) {
        GunAmmoStore.Profile profile = plugin.getAmmoStore().get(gunId);
        int ammo = ZeusDamageRule.isZeus(gunId) ? 1 : ArenaReserveAmmo.magazine(plugin.getCs2Weapons().resolveGun(gunId),
                (profile != null) ? profile.capacity() : 30);
        var cs2 = plugin.getCs2Weapons().resolveGun(gunId);
        String fireMode = cs2 != null ? cs2.matchFireMode("") : profile == null ? "AUTO" : profile.defaultFireMode();
        float cmd = (float) plugin.getGunRegistry().getCustomModelData(gunId);
        ItemStack item = createArenaGun(gunId, ammo, fireMode, cmd);
        if (item == null) {
            plugin.getLogger().warning(
                    "[WeaponGiver] ProxyGunFactory returned null for gunId=" + gunId);
            return MutationResult.INVALID_ITEM;
        }
        ProxyGunFactory.applyDisplayName(item, plugin.getGunRegistry().getDisplayName(gunId));
        MutationResult given = add(player, item, hotbarSlot);
        if (given == MutationResult.SUCCESS) giveReserveMagazines(player, gunId, ammo);
        return given;
    }

    /**
     * Arena shop/loadout guns only. Snipers get their pack scope in NBT so the
     * client can zoom after the paper proxy is rebuilt; the USP-S and the M4A1-S come with their silencer.
     */
    private ItemStack createArenaGun(String gunId, int ammo, String fireMode, float cmd) {
        MatchMagazine.Load load = MatchMagazine.load(ammo, plugin.getAmmoStore().get(gunId).isOpenBolt());
        String scopeId = CsgoSniperScopePolicy.scopeId(gunId, plugin.getAttachmentMetadata());
        var weapon = plugin.getCs2Weapons().resolveGun(gunId);
        String silencer = weapon == null || !weapon.usesSecondaryWhenSilenced() ? null : Silencer.part(gunId, plugin.getAttachmentMetadata());
        if (scopeId == null && silencer == null) {
            return ProxyGunFactory.create(gunId, load.ammo(), fireMode, load.chambered(), cmd);
        }
        Map<AttachmentMetadataStore.Type, ProxyItemReader.AttachmentState> attachments = new java.util.EnumMap<>(AttachmentMetadataStore.Type.class);
        if (scopeId != null) attachments.put(AttachmentMetadataStore.Type.SCOPE, new ProxyItemReader.AttachmentState(scopeId, ProxyGunFactory.attachmentItemSnbt(scopeId)));
        if (silencer != null) attachments.put(AttachmentMetadataStore.Type.MUZZLE, new ProxyItemReader.AttachmentState(silencer, ProxyGunFactory.attachmentItemSnbt(silencer)));
        ProxyItemReader.ProxyState state = new ProxyItemReader.ProxyState(
                gunId, UUID.randomUUID().toString(), load.ammo(), fireMode, load.chambered(), null, false, attachments);
        return ProxyGunFactory.create(ProxyGunFactory.withBuiltins(state), cmd, 1);
    }

    /**
     * CSGO loadout: magazine in the gun plus its reserve as ammo proxies (the CS2
     * reserve for a CS2 weapon, two magazines otherwise).
     * Knives and unresolved gun ids get no reserve ammo.
     */
    private void giveReserveMagazines(Player player, String gunId, int magazineSize) {
        if (!ArenaReserveAmmo.needed(gunId, magazineSize)) return;
        String ammoId = plugin.getAmmoStore().getAmmoId(gunId);
        if (ammoId == null || ammoId.isBlank()) return;
        grantReserve(player, gunId, ammoId, ArenaReserveAmmo.reserve(plugin.getCs2Weapons().resolveGun(gunId), magazineSize));
    }

    /**
     * Survivor refill: each Arena kit gun magazine to full + chamber,
     * reserve ammo reset to exactly two magazines. Knives are skipped.
     * Matches {@link WeaponGiverPort#refillKitAmmo(Player)}.
     */
    public void refillKitAmmo(Player player) {
        normalizeKitAmmo(player);
    }

    @Override
    public void normalizeKitAmmo(Player player) {
        if (player == null || !player.isOnline()) return;
        var inv = player.getInventory();
        java.util.List<ArenaReserveAmmo.GunNeed> guns = new java.util.ArrayList<>();
        boolean changed = false;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack rebuilt = refillKitGun(inv.getItem(i), guns);
            if (rebuilt != null) {
                inv.setItem(i, null);
                inv.setItem(i, rebuilt);
                changed = true;
            }
        }
        if (clearKitAmmo(player)) changed = true;
        for (ArenaReserveAmmo.GunNeed gun : guns) {
            if (grantReserve(player, gun.gunId(), gun.ammoId(), gun.reserveRounds())) changed = true;
        }
        if (changed) player.updateInventory();
    }

    @Override
    public int takeReserve(Player player, ItemStack gun) {
        ArenaReserveAmmo.GunNeed own = needOf(gun);
        if (player == null || own == null) return 0;
        var inv = player.getInventory();
        int taken = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (!own.gunId().equals(ProxyItemReader.readAmmoGun(item))) continue;
            taken += item.getAmount();
            inv.setItem(i, null);
        }
        return taken;
    }

    @Override
    public void noteWeaponSwitch(Player player, ItemStack next) {
        plugin.getShootHandler().cancelReload(player.getUniqueId());
        plugin.getShootHandler().noteWeaponSwitch(player, next);
    }

    @Override
    public org.bukkit.util.Vector movement(Player player) {
        return plugin.getMovementTracker() == null ? new org.bukkit.util.Vector() : plugin.getMovementTracker().velocity(player);
    }

    /** Rounds in the inventory that are the reserve of this gun. */
    private static int reserveOf(Player player, String gunId) {
        var inv = player.getInventory();
        int carried = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (gunId.equals(ProxyItemReader.readAmmoGun(item))) carried += item.getAmount();
        }
        return carried;
    }

    @Override
    public void giveReserve(Player player, ItemStack gun, int rounds) {
        ArenaReserveAmmo.GunNeed need = needOf(gun);
        if (player != null && need != null) grantReserve(player, need.gunId(), need.ammoId(), rounds);
    }

    @Override
    public boolean isUnused(Player player, ItemStack gun) {
        ProxyItemReader.ProxyState state = ProxyItemReader.readState(gun);
        if (state == null) return true;
        int loaded = state.ammo() + (state.bulletInBarrel() ? 1 : 0);
        if (ZeusDamageRule.isZeus(state.gunId())) return loaded >= 1;
        ArenaReserveAmmo.GunNeed need = needOf(gun);
        if (need == null) return true;
        // Reloading fills the magazine again, but the reserve shows that it was fired.
        return loaded >= need.magazineSize() && reserveOf(player, need.gunId()) >= need.reserveRounds();
    }

    /** Magazine, ammo type and reserve of a match gun; null for anything without ammo. */
    private ArenaReserveAmmo.@Nullable GunNeed needOf(@Nullable ItemStack item) {
        if (item == null || !ProxyGunFactory.TYPE_GUN.equals(ProxyItemReader.readProxyType(item))) return null;
        String gunId = ProxyItemReader.readGunId(item);
        GunAmmoStore.Profile profile = plugin.getAmmoStore().get(gunId);
        var cs2 = plugin.getCs2Weapons().resolveGun(gunId);
        int magazine = ArenaReserveAmmo.magazine(cs2, profile != null ? profile.capacity() : 30);
        String ammoId = plugin.getAmmoStore().getAmmoId(gunId);
        if (!ArenaReserveAmmo.needed(gunId, magazine) || ammoId == null || ammoId.isBlank()) return null;
        return new ArenaReserveAmmo.GunNeed(gunId, ammoId, magazine, ArenaReserveAmmo.reserve(cs2, magazine));
    }

    @Override
    public void sweepNonKitItems(Player player) {
        if (player == null || !player.isOnline()) return;
        var inv = player.getInventory();
        boolean changed = false;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir()) continue;
            if (ProxyGunFactory.isArenaKitItem(item)) continue;
            inv.setItem(i, null);
            changed = true;
        }
        ItemStack[] armor = inv.getArmorContents();
        if (armor != null) {
            boolean armorChanged = false;
            for (int i = 0; i < armor.length; i++) {
                ItemStack piece = armor[i];
                if (piece == null || piece.getType().isAir() || ProxyGunFactory.isArenaKitItem(piece)) continue;
                armor[i] = null;
                armorChanged = true;
            }
            if (armorChanged) {
                inv.setArmorContents(armor);
                changed = true;
            }
        }
        ItemStack offhand = inv.getItemInOffHand();
        if (offhand != null && !offhand.getType().isAir() && !ProxyGunFactory.isArenaKitItem(offhand)) {
            inv.setItemInOffHand(null);
            changed = true;
        }
        if (changed) player.updateInventory();
    }

    private ItemStack refillKitGun(ItemStack item, java.util.List<ArenaReserveAmmo.GunNeed> guns) {
        if (!ProxyGunFactory.isArenaKitItem(item)) return null;
        if (!ProxyGunFactory.TYPE_GUN.equals(ProxyItemReader.readProxyType(item))) return null;
        ProxyItemReader.ProxyState state = ProxyItemReader.readState(item);
        if (state == null) return null;
        String gunId = state.gunId();
        GunAmmoStore.Profile profile = plugin.getAmmoStore().get(gunId);
        var cs2 = plugin.getCs2Weapons().resolveGun(gunId);
        int capacity = ArenaReserveAmmo.magazine(cs2, profile != null ? profile.capacity() : 30);
        boolean zeus = ZeusDamageRule.isZeus(gunId);
        if (!zeus && !ArenaReserveAmmo.needed(gunId, capacity)) return null;
        String ammoId = plugin.getAmmoStore().getAmmoId(gunId);
        if (!zeus && ammoId != null && !ammoId.isBlank()) {
            guns.add(new ArenaReserveAmmo.GunNeed(gunId, ammoId, capacity,
                    ArenaReserveAmmo.reserve(cs2, capacity)));
        }
        MatchMagazine.Load load = zeus ? new MatchMagazine.Load(1, false)
                : MatchMagazine.load(capacity, profile != null && profile.isOpenBolt());
        float cmd = plugin.getGunRegistry().getCustomModelData(gunId);
        ProxyItemReader.ProxyState updated = new ProxyItemReader.ProxyState(
                state.gunId(), state.instanceId(), load.ammo(),
                cs2 != null ? cs2.matchFireMode(state.fireMode()) : state.fireMode(),
                load.chambered(), state.displayId(), state.attachmentLock(), state.attachments(),
                state.enchantments(), state.durability(), state.maxDurability());
        ItemStack rebuilt = ProxyGunFactory.create(updated, cmd, Math.max(1, item.getAmount()), item);
        if (rebuilt == null) return null;
        ProxyGunFactory.markArenaKit(rebuilt);
        ProxyGunFactory.applyDisplayName(rebuilt, plugin.getGunRegistry().getDisplayName(gunId));
        return rebuilt;
    }

    private boolean clearKitAmmo(Player player) {
        var inv = player.getInventory();
        boolean changed = false;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (!ProxyGunFactory.isArenaKitItem(item)) continue;
            if (!ProxyGunFactory.TYPE_AMMO.equals(ProxyItemReader.readProxyType(item))) continue;
            inv.setItem(i, null);
            changed = true;
        }
        return changed;
    }

    private boolean grantReserve(Player player, String gunId, String ammoId, int targetRounds) {
        int remaining = Math.max(0, targetRounds);
        boolean granted = false;
        while (remaining > 0) {
            int stack = Math.min(64, remaining);
            ItemStack reserve = ProxyGunFactory.createAmmo(ammoId, stack, gunId);
            if (reserve == null) return granted;
            if (add(player, reserve) != MutationResult.SUCCESS) return granted;
            remaining -= stack;
            granted = true;
        }
        return granted;
    }

    @Override
    public MutationResult giveMelee(Player player, String meleeId) {
        ItemStack item = ProxyGunFactory.createMelee(meleeId, 1);
        if (item == null) {
            plugin.getLogger().warning(
                    "[WeaponGiver] ProxyGunFactory returned null for meleeId=" + meleeId);
            return MutationResult.INVALID_ITEM;
        }
        return add(player, item, HotbarSlots.MELEE);
    }

    @Override
    public MutationResult giveThrowable(Player player, String throwableId) {
        return giveThrowable(player, throwableId, HotbarSlots.placeFor(player.getInventory(), throwableId, this::readKitIdentity));
    }

    @Override
    public MutationResult giveThrowable(Player player, String throwableId, int hotbarSlot) {
        ItemStack item = ProxyGunFactory.createThrowable(throwableId, 1);
        return item == null ? MutationResult.INVALID_ITEM : add(player, item, hotbarSlot);
    }

    private MutationResult add(Player player, ItemStack item) {
        return add(player, item, -1);
    }

    private MutationResult add(Player player, ItemStack item, int hotbarSlot) {
        if (!player.isOnline()) return MutationResult.PLAYER_UNAVAILABLE;
        ProxyGunFactory.markArenaKit(item);
        if (ProxyGunFactory.TYPE_AMMO.equals(ProxyItemReader.readProxyType(item))) {
            return addToBackpack(player, item);
        }
        if (hotbarSlot >= 0 && hotbarSlot <= 8) {
            return putHotbar(player, item, hotbarSlot);
        }
        return player.getInventory().addItem(item).isEmpty()
                ? MutationResult.SUCCESS : MutationResult.NO_SPACE;
    }

    private MutationResult putHotbar(Player player, ItemStack item, int slot) {
        var inventory = player.getInventory();
        ItemStack existing = inventory.getItem(slot);
        if (existing != null && !existing.getType().isAir() && existing.isSimilar(item)) {
            int next = existing.getAmount() + item.getAmount();
            if (next <= existing.getMaxStackSize()) {
                existing.setAmount(next);
                return MutationResult.SUCCESS;
            }
        }
        if (existing != null && !existing.getType().isAir()) {
            if (addToBackpack(player, existing) != MutationResult.SUCCESS
                    && !player.getInventory().addItem(existing).isEmpty()) {
                return MutationResult.NO_SPACE;
            }
        }
        inventory.setItem(slot, item);
        return MutationResult.SUCCESS;
    }

    /** Shop guns and spare ammo go into backpack slots 9–35, never the hotbar. */
    private MutationResult addToBackpack(Player player, ItemStack item) {
        var inventory = player.getInventory();
        for (int slot = 9; slot <= 35; slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (existing != null && existing.isSimilar(item)
                    && existing.getAmount() + item.getAmount() <= existing.getMaxStackSize()) {
                existing.setAmount(existing.getAmount() + item.getAmount());
                return MutationResult.SUCCESS;
            }
        }
        for (int slot = 9; slot <= 35; slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (existing == null || existing.getType().isAir()) {
                inventory.setItem(slot, item);
                return MutationResult.SUCCESS;
            }
        }
        return MutationResult.NO_SPACE;
    }

    /**
     * Removes only TACZ proxy items issued by the current Arena match.
     *
     * <p>Unmarked proxy items belong to the player's normal inventory and must
     * survive both round cleanup and recovery failure. Arena-issued items are
     * identified by the {@code yg_arena:kit} PDC marker added in {@link #add}.
     */
    @Override
    public void clearTaczItems(Player player) {
        if (player == null || !player.isOnline()) return;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (ProxyGunFactory.isArenaKitItem(item)) inv.setItem(i, null);
        }
        ItemStack[] armor = inv.getArmorContents();
        if (armor != null) {
            boolean changed = false;
            for (int i = 0; i < armor.length; i++) {
                if (ProxyGunFactory.isArenaKitItem(armor[i])) {
                    armor[i] = null;
                    changed = true;
                }
            }
            if (changed) inv.setArmorContents(armor);
        }
        if (ProxyGunFactory.isArenaKitItem(inv.getItemInOffHand())) {
            inv.setItemInOffHand(null);
        }
    }

    @Override
    public boolean isArenaKitItem(ItemStack item) {
        return ProxyGunFactory.isArenaKitItem(item);
    }

    /**
     * Extracts the TACZ {@code GunId} NBT tag from a vanilla proxy item.
     *
     * @return the gun ID (e.g. {@code "cs2guns:ak47_bamboo"}), or {@code null}
     *         if the item is not a proxy gun
     */
    public @Nullable String extractGunId(@Nullable ItemStack item) {
        return ProxyItemReader.readGunId(item);
    }

    public @Nullable String readProxyType(@Nullable ItemStack item) {
        return ProxyItemReader.readProxyType(item);
    }

    public @Nullable String readMeleeId(@Nullable ItemStack item) {
        return ProxyItemReader.readMeleeId(item);
    }

    public @Nullable String readThrowableId(@Nullable ItemStack item) {
        return ProxyItemReader.readThrowableId(item);
    }
}
