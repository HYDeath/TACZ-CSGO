package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.integration.RestrictedItemAcquisitionGate;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.inventory.ItemStack;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 规范化 Fabric 客户端提交的 TACZ typed proxy，并修正枪械 CustomModelData。
 */
public final class CreativeSlotListener implements Listener {

    private final TaczBridgePlugin plugin;
    private final RestrictedItemAcquisitionGate acquisitionGate;

    public CreativeSlotListener(TaczBridgePlugin plugin,
                                RestrictedItemAcquisitionGate acquisitionGate) {
        this.plugin = plugin;
        this.acquisitionGate = acquisitionGate;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCreativeSlot(InventoryCreativeEvent event) {
        ItemStack cursor = event.getCursor();
        if (cursor == null || cursor.getType() != Material.PAPER) return;

        String type = ProxyItemReader.readProxyType(cursor);
        if (type == null) {
            // Legacy gun proxies did not carry a type tag.
            if (ProxyItemReader.readState(cursor) == null) return;
            type = ProxyGunFactory.TYPE_GUN;
        }

        if (ProxyGunFactory.TYPE_THROWABLE.equals(type)) {
            String throwableId = ProxyItemReader.readThrowableId(cursor);
            if (!acquisitionGate.canAcquire((Player) event.getWhoClicked(), throwableId)) {
                event.setCancelled(true);
                return;
            }
        }

        Normalization normalized = switch (type) {
            case ProxyGunFactory.TYPE_GUN -> normalizeGun((Player) event.getWhoClicked(), event.getSlot(), cursor);
            case ProxyGunFactory.TYPE_ATTACHMENT -> normalizeAttachment(cursor);
            case ProxyGunFactory.TYPE_AMMO -> normalizeAmmo(cursor);
            case ProxyGunFactory.TYPE_MELEE -> normalizeMelee(cursor);
            case ProxyGunFactory.TYPE_THROWABLE -> normalizeThrowable(cursor);
            case ProxyGunFactory.TYPE_BLOCK -> normalizeBlock(cursor);
            default -> Normalization.reject("unknown proxy type");
        };

        if (normalized.item() == null) {
            if (plugin.isDebug()) {
                plugin.getLogger().warning("[TaczBridge] Rejected malformed creative proxy type="
                        + sanitize(type) + " slot=" + event.getSlot()
                        + " reason=" + sanitize(normalized.reason()));
            }
            event.setCancelled(true);
            return;
        }

        ItemStack proper = normalized.item();

        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge] CreativeSlot type=" + type
                    + " count=" + proper.getAmount()
                    + " slot=" + event.getSlot()
                    + " player=" + ((Player) event.getWhoClicked()).getName());
        }
        event.setCursor(proper);
    }

    private Normalization normalizeGun(Player player, int rawSlot, ItemStack cursor) {
        ProxyItemReader.ProxyState state = ProxyItemReader.readState(cursor);
        if (state == null) return Normalization.reject("missing or invalid gun state");
        var gunProfile = plugin.getAttachmentMetadata().gun(state.gunId());
        if (!state.attachments().isEmpty() && gunProfile == null) {
            return Normalization.reject("unknown gun id=" + state.gunId());
        }
        var trustedAttachments = new EnumMap<AttachmentMetadataStore.Type, ProxyItemReader.AttachmentState>(
                AttachmentMetadataStore.Type.class);
        for (var entry : state.attachments().entrySet()) {
            AttachmentMetadataStore.AttachmentProfile attachment =
                    plugin.getAttachmentMetadata().attachment(entry.getValue().id());
            if (attachment == null) {
                return Normalization.reject("unknown attachment id=" + entry.getValue().id()
                        + " slotType=" + entry.getKey());
            }
            if (attachment.type() != entry.getKey()) {
                return Normalization.reject("attachment type mismatch id=" + entry.getValue().id()
                        + " slotType=" + entry.getKey() + " trustedType=" + attachment.type());
            }
            if (!gunProfile.allows(entry.getKey(), entry.getValue().id(), plugin.getAttachmentMetadata().aliases())) {
                return Normalization.reject("incompatible attachment id=" + entry.getValue().id()
                        + " gun=" + state.gunId() + " type=" + entry.getKey());
            }
            String clean = ProxyGunFactory.attachmentItemSnbt(entry.getValue().id());
            int laser = ProxyGunFactory.laserColor(entry.getValue().itemStackSnbt());
            trustedAttachments.put(entry.getKey(), new ProxyItemReader.AttachmentState(
                    entry.getValue().id(), laser < 0 ? clean : ProxyGunFactory.withLaserColor(clean, laser)));
        }
        String instanceId = state.instanceId() == null
                ? UUID.randomUUID().toString() : state.instanceId();
        var ammoProfile = plugin.getAmmoStore().get(state.gunId());
        ProxyItemReader.ProxyState existing = existingGunState(player, rawSlot, state.gunId());
        boolean sameInstance = existing != null && existing.instanceId() != null
                && existing.instanceId().equals(state.instanceId());
        int authoritativeCapacity = effectiveCapacity(state, ammoProfile.capacity());
        boolean newCreativeGun = state.instanceId() == null;
        int authoritativeAmmo = newCreativeGun
                ? authoritativeCapacity
                : sameInstance ? existing.ammo() : Math.max(0, Math.min(state.ammo(), authoritativeCapacity));
        boolean authoritativeChamber = newCreativeGun
                ? !ammoProfile.isOpenBolt() && !ammoProfile.isManualAction()
                : sameInstance ? existing.bulletInBarrel() : state.bulletInBarrel();
        String authoritativeMode = ammoProfile.sanitizeFireMode(
                sameInstance ? existing.fireMode() : state.fireMode());
        ProxyItemReader.ProxyState normalized = new ProxyItemReader.ProxyState(
                state.gunId(), instanceId, authoritativeAmmo, authoritativeMode,
                authoritativeChamber, state.displayId(), state.attachmentLock(), trustedAttachments,
                state.enchantments(), state.durability(), state.maxDurability());
        // A gun fresh from the creative tab gets its pack's built-in parts, like any new gun.
        if (newCreativeGun) normalized = ProxyGunFactory.withBuiltins(normalized);
        float cmd = (float) plugin.getGunRegistry().getCustomModelData(state.gunId());
        ItemStack rebuilt = ProxyGunFactory.create(normalized, cmd, cursor.getAmount(), cursor);
        if (rebuilt != null) ProxyGunFactory.applyDisplayName(rebuilt, plugin.getGunRegistry().getDisplayName(state.gunId()));
        return rebuilt == null ? Normalization.reject("trusted gun rebuild failed") : Normalization.accept(rebuilt);
    }

    private ProxyItemReader.ProxyState existingGunState(Player player, int rawSlot, String gunId) {
        if (rawSlot < 0) return null;
        ItemStack existing = player.getOpenInventory().getItem(rawSlot);
        ProxyItemReader.ProxyState state = ProxyItemReader.readState(existing);
        return state != null && state.gunId().equalsIgnoreCase(gunId) ? state : null;
    }

    private int effectiveCapacity(ProxyItemReader.ProxyState state, int baseCapacity) {
        var mag = state.attachment(AttachmentMetadataStore.Type.EXTENDED_MAG);
        if (mag == null) return baseCapacity;
        var attachment = plugin.getAttachmentMetadata().attachment(mag.id());
        var gun = plugin.getAttachmentMetadata().gun(state.gunId());
        if (attachment == null || gun == null || !gun.allows(AttachmentMetadataStore.Type.EXTENDED_MAG, mag.id(),
                plugin.getAttachmentMetadata().aliases())) {
            return baseCapacity;
        }
        return gun.capacityForLevel(baseCapacity,
                plugin.getAttachmentMetadata().extendedMagLevel(state.gunId(), mag.id()));
    }
    private Normalization normalizeAmmo(ItemStack cursor) {
        String id = ProxyItemReader.readAmmoId(cursor);
        if (id == null || id.isBlank()) return Normalization.reject("missing AmmoId");
        ItemStack rebuilt = ProxyGunFactory.createAmmo(id, cursor.getAmount());
        return rebuilt == null ? Normalization.reject("ammo rebuild failed") : Normalization.accept(rebuilt);
    }
    private Normalization normalizeAttachment(ItemStack cursor) {
        String submittedType = ProxyItemReader.readAttachmentType(cursor);
        ProxyItemReader.AttachmentState state = ProxyItemReader.readAttachment(cursor);
        if (state == null) {
            return Normalization.reject("missing AttachmentId submittedType=" + submittedType);
        }
        AttachmentMetadataStore.AttachmentProfile profile =
                plugin.getAttachmentMetadata().attachment(state.id());
        if (profile != null && submittedType != null
                && !profile.type().name().equals(submittedType.toUpperCase(Locale.ROOT))) {
            return Normalization.reject("AttachmentType mismatch id=" + state.id()
                    + " submittedType=" + submittedType + " trustedType=" + profile.type());
        }
        ItemStack rebuilt = ProxyGunFactory.createAttachment(state.id(), cursor.getAmount());
        return rebuilt == null ? Normalization.reject("trusted attachment rebuild failed id=" + state.id())
                : Normalization.accept(rebuilt);
    }

    private Normalization normalizeBlock(ItemStack cursor) {
        String blockId = ProxyItemReader.readBlockId(cursor);
        if (blockId == null || plugin.getWorkbenchProfiles().find(blockId) == null) {
            return Normalization.reject("unknown BlockId=" + blockId);
        }
        return Normalization.accept(cursor.asOne());
    }

    private static Normalization normalizeMelee(ItemStack cursor) {
        String id = ProxyItemReader.readMeleeId(cursor);
        if (id == null) return Normalization.reject("missing melee id");
        ItemStack rebuilt = ProxyGunFactory.createMelee(id, cursor.getAmount());
        return rebuilt == null ? Normalization.reject("trusted melee rebuild failed") : Normalization.accept(rebuilt);
    }

    private static Normalization normalizeThrowable(ItemStack cursor) {
        String id = ProxyItemReader.readThrowableId(cursor);
        if (id == null) return Normalization.reject("missing throwable id");
        ItemStack rebuilt = ProxyGunFactory.createThrowable(id, cursor.getAmount());
        return rebuilt == null ? Normalization.reject("trusted throwable rebuild failed") : Normalization.accept(rebuilt);
    }

    private static String sanitize(String value) {
        if (value == null) return "<missing>";
        String cleaned = value.replaceAll("[^A-Za-z0-9_:.#/-]", "?");
        return cleaned.length() <= 96 ? cleaned : cleaned.substring(0, 96) + "...";
    }

    private record Normalization(ItemStack item, String reason) {
        private static Normalization accept(ItemStack item) { return new Normalization(item, ""); }
        private static Normalization reject(String reason) { return new Normalization(null, reason); }
    }
}
