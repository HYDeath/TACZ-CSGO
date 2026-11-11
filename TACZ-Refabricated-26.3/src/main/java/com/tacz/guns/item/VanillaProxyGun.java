package com.tacz.guns.item;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IAnimationItem;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import com.tacz.guns.util.AllowAttachmentTagMatcher;
import cn.sh1rocu.tacz.util.ItemNbt;
import cn.sh1rocu.tacz.api.extension.IItem;
import cn.sh1rocu.tacz.client.renderer.BuiltinItemRendererRegistry;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;

/**
 * Singleton {@link IGun} implementation for <em>vanilla proxy gun</em> items.
 *
 * <h3>What is a VanillaProxyGun?</h3>
 * TACZServerBridge (the Paper/Folia server plugin) never creates real TACZ gun
 * items.  Instead it creates {@code minecraft:paper} items whose
 * {@code minecraft:custom_data} contains the same NBT keys as a real TACZ gun:
 * {@code GunId}, {@code GunCurrentAmmoCount}, {@code GunFireMode},
 * {@code HasBulletInBarrel}, {@code GunDisplayId}, plus the bridge-specific
 * marker {@code TaczBridgeProxy:1b}.
 *
 * <h3>How it works</h3>
 * {@link IGun#getIGunOrNull} has been patched to detect that marker and return
 * this singleton instead of {@code null}.  Because every method in
 * {@link GunItemDataAccessor} already reads from {@code minecraft:custom_data}
 * via {@link cn.sh1rocu.tacz.util.ItemNbt#getOrCreateTag}, all gun-data
 * accessors ({@code getGunId}, {@code getFireMode}, {@code getCurrentAmmoCount},
 * …) work without any further modification.
 *
 * <h3>Why not extend AbstractGunItem?</h3>
 * {@code AbstractGunItem extends Item}, and MC 26.1.2+ requires every {@code Item}
 * constructor to receive a registry-bound {@code Properties} with an item ID.
 * This singleton is never registered in the Minecraft item registry (the actual
 * item on the wire is {@code minecraft:paper}), so extending {@code Item} would
 * cause a {@link NullPointerException} ("Item id not set") at class-load time.
 * Instead we implement all required interfaces directly.
 */
public final class VanillaProxyGun implements IGun, GunItemDataAccessor, IAnimationItem, IItem {

    /** The one and only instance.  Also registers itself in {@link IGun#VANILLA_PROXY}. */
    public static final VanillaProxyGun INSTANCE = new VanillaProxyGun();

    private VanillaProxyGun() {
        // Self-register so IGun.getIGunOrNull() can return us without a direct import.
        IGun.VANILLA_PROXY.set(this);
    }

    // ── IAnimationItem ───────────────────────────────────────────────────────

    /**
     * Two proxy stacks are "the same" for animation purposes when they share
     * the same GunId (and thus the same model / state machine).
     */
    @Override
    public boolean isSame(ItemStack stack1, ItemStack stack2) {
        return Objects.equals(getGunId(stack1), getGunId(stack2));
    }

    // ── IItem overrides ──────────────────────────────────────────────────────

    /** Proxy guns never stack. */
    @Override
    public int tacz$getMaxStackSize(ItemStack stack) {
        return 1;
    }

    @Override
    public boolean tacz$onEntitySwing(ItemStack stack, LivingEntity entity) {
        return true;
    }

    /**
     * Never called for proxy items — the underlying {@code minecraft:paper}
     * item drives the vanilla render path, and TACZ rendering is intercepted
     * via the {@link IGun#getIGunOrNull} patch in the mixin layer.
     */
    @Override
    @Environment(EnvType.CLIENT)
    public BuiltinItemRendererRegistry.DynamicItemRenderer getCustomRenderer() {
        return null;
    }

    @Override
    public ItemStack getBuiltinAttachment(ItemStack gun, AttachmentType type) {
        // Bridge proxy guns only have attachments explicitly stored by the server.
        // Pack-level built-ins are not physically present on the Paper proxy and must
        // not turn a bare weapon into a scoped weapon on the client.
        return ItemStack.EMPTY;
    }

    @Override
    public Identifier getBuiltInAttachmentId(ItemStack gun, AttachmentType type) {
        return com.tacz.guns.api.DefaultAssets.EMPTY_ATTACHMENT_ID;
    }

    // ── IGun methods not covered by GunItemDataAccessor defaults ─────────────

    /** Uses the same resource-pack compatibility tags as real TACZ gun items. */
    @Override
    public boolean allowAttachment(ItemStack gun, ItemStack attachment) {
        IAttachment iAttachment = IAttachment.getIAttachmentOrNull(attachment);
        return iAttachment != null
                && AllowAttachmentTagMatcher.match(getGunId(gun),
                iAttachment.getAttachmentId(attachment));
    }

    /** Uses the gun data's declared attachment slots. */
    @Override
    public boolean allowAttachmentType(ItemStack gun, AttachmentType type) {
        // A bridge proxy carries the authoritative attachment stack in its NBT.
        // Keep those stacks readable even when the local gun JSON has no slot list.
        CompoundTag tag = ItemNbt.readTag(gun);
        if (tag != null && tag.contains(GunItemDataAccessor.GUN_ATTACHMENT_BASE + type.name())) {
            return true;
        }
        return TimelessAPI.getCommonGunIndex(getGunId(gun))
                .map(index -> index.getGunData().getAllowAttachments())
                .map(types -> types != null && types.contains(type))
                .orElse(false);
    }

    /** No-op: client has no inventory access. */
    @Override
    public void dropAllAmmo(Player player, ItemStack gun) {
        // no-op
    }

    /**
     * Proxy guns never use inventory ammo; the server manages ammo count
     * directly in the {@code GunCurrentAmmoCount} NBT key.
     */
    @Override
    public boolean useInventoryAmmo(ItemStack gun) {
        return false;
    }

    @Override
    public boolean hasInventoryAmmo(LivingEntity shooter, ItemStack gun, boolean needCheckAmmo) {
        return false;
    }

    /**
     * Reads RPM from the gun index if loaded; falls back to 600 RPM so the
     * client timing system never divides by zero.
     */
    @Override
    public int getRPM(ItemStack gun) {
        return TimelessAPI.getCommonGunIndex(getGunId(gun))
                .map(idx -> (int) idx.getGunData().getRoundsPerMinute())
                .orElse(600);
    }

    /** Proxy guns allow crawling by default. */
    @Override
    public boolean isCanCrawl(ItemStack gun) {
        return true;
    }

    // ── Level / XP system — proxy guns carry no levelling state ──────────────

    @Override
    public int getLevel(int exp) {
        return 0;
    }

    @Override
    public int getExp(int level) {
        return 0;
    }

    @Override
    public int getMaxLevel() {
        return 0;
    }
}
