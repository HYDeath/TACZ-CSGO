package com.tacz.guns.api.item.nbt;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.resource.index.CommonGunIndex;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Objects;

public interface GunItemDataAccessor extends IGun {
    String GUN_ID_TAG = "GunId";
    String GUN_FIRE_MODE_TAG = "GunFireMode";
    String GUN_HAS_BULLET_IN_BARREL = "HasBulletInBarrel";
    String GUN_CURRENT_AMMO_COUNT_TAG = "GunCurrentAmmoCount";
    String GUN_ATTACHMENT_BASE = "Attachment";
    /**
     * 第 16 轮：26.2 的 ItemStack NBT 布局为 {@code {id, count, components:{...}}}。
     * 已安装配件自身的数据存在 components 下的 minecraft:custom_data 里。
     * 旧代码沿用 1.20.x 的 {@code "tag"} 子键，在 26.2 上恒查不到。
     */
    String COMPONENTS_TAG = "components";
    /** {@code DataComponents.CUSTOM_DATA.toString()} 的值，已实测确认。 */
    String CUSTOM_DATA_KEY = "minecraft:custom_data";
    String GUN_EXP_TAG = "GunLevelExp";
    String GUN_DUMMY_AMMO = "DummyAmmo";
    String GUN_MAX_DUMMY_AMMO = "MaxDummyAmmo";
    String GUN_ATTACHMENT_LOCK = "AttachmentLock";
    String GUN_DISPLAY_ID_TAG = "GunDisplayId";
    String BRIDGE_REBUILT_MARKER = "TaczBridgeClientRebuilt";
    String BUILTIN_SCOPE_ZOOM_NUMBER_TAG = "BuiltinScopeZoomNumber";
    String LASER_COLOR_TAG = "LaserColor";
    String GUN_OVERHEAT_TAG = "HeatAmount";
    String GUN_OVERHEAT_LOCK_TAG = "OverHeated";

    @Override
    default boolean useDummyAmmo(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt != null && nbt.contains(GUN_DUMMY_AMMO);
    }

    @Override
    default int getDummyAmmoAmount(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt == null ? 0 : Math.max(0, nbt.getIntOr(GUN_DUMMY_AMMO, 0));
    }

    @Override
    default void setDummyAmmoAmount(ItemStack gun, int amount) {
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        nbt.putInt(GUN_DUMMY_AMMO, Math.max(amount, 0));
    }

    @Override
    default void addDummyAmmoAmount(ItemStack gun, int amount) {
        if (!useDummyAmmo(gun)) {
            return;
        }
        int maxDummyAmmo = Integer.MAX_VALUE;
        if (hasMaxDummyAmmo(gun)) {
            maxDummyAmmo = getMaxDummyAmmoAmount(gun);
        }
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        amount = Math.min(getDummyAmmoAmount(gun) + amount, maxDummyAmmo);
        nbt.putInt(GUN_DUMMY_AMMO, Math.max(amount, 0));
    }

    @Override
    default boolean hasMaxDummyAmmo(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt != null && nbt.contains(GUN_MAX_DUMMY_AMMO);
    }

    @Override
    default int getMaxDummyAmmoAmount(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt == null ? 0 : Math.max(0, nbt.getIntOr(GUN_MAX_DUMMY_AMMO, 0));
    }

    @Override
    default void setMaxDummyAmmoAmount(ItemStack gun, int amount) {
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        nbt.putInt(GUN_MAX_DUMMY_AMMO, Math.max(amount, 0));
    }

    @Override
    default boolean hasAttachmentLock(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt != null && nbt.contains(GUN_ATTACHMENT_LOCK) && nbt.getBooleanOr(GUN_ATTACHMENT_LOCK, false);
    }

    @Override
    default void setAttachmentLock(ItemStack gun, boolean lock) {
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        nbt.putBoolean(GUN_ATTACHMENT_LOCK, lock);
    }

    @Override
    @Nonnull
    default Identifier getGunId(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        if (nbt != null && nbt.contains(GUN_ID_TAG)) {
            Identifier gunId = IdentifierCache.parse(nbt.getStringOr(GUN_ID_TAG, ""));
            return Objects.requireNonNullElse(gunId, DefaultAssets.EMPTY_GUN_ID);
        }
        return DefaultAssets.EMPTY_GUN_ID;
    }

    @Override
    default void setGunId(ItemStack gun, @Nullable Identifier gunId) {
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        if (gunId != null) {
            nbt.putString(GUN_ID_TAG, gunId.toString());
        }
    }

    @Override
    @NotNull
    default Identifier getGunDisplayId(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        if (nbt != null && nbt.contains(GUN_DISPLAY_ID_TAG)) {
            Identifier gunDisplayId = IdentifierCache.parse(nbt.getStringOr(GUN_DISPLAY_ID_TAG, ""));
            return Objects.requireNonNullElse(gunDisplayId, DefaultAssets.DEFAULT_GUN_DISPLAY_ID);
        }
        return DefaultAssets.DEFAULT_GUN_DISPLAY_ID;
    }

    @Override
    default void setGunDisplayId(ItemStack gun, Identifier displayId) {
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        if (displayId != null) {
            nbt.putString(GUN_DISPLAY_ID_TAG, displayId.toString());
        }
    }

    @Override
    default int getLevel(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        if (nbt != null && nbt.contains(GUN_EXP_TAG)) {
            return getLevel(nbt.getIntOr(GUN_EXP_TAG, 0));
        }
        return 0;
    }

    @Override
    default int getExp(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        if (nbt != null && nbt.contains(GUN_EXP_TAG)) {
            return nbt.getIntOr(GUN_EXP_TAG, 0);
        }
        return 0;
    }

    @Override
    default int getExpToNextLevel(ItemStack gun) {
        int exp = getExp(gun);
        int level = getLevel(exp);
        if (level >= getMaxLevel()) {
            return 0;
        }
        int nextLevelExp = getExp(level + 1);
        return nextLevelExp - exp;
    }

    @Override
    default int getExpCurrentLevel(ItemStack gun) {
        int exp = getExp(gun);
        int level = getLevel(exp);
        // getExp(level) is documented as the cumulative threshold at which this level starts.
        // The inherited level - 1 subtraction was inconsistent with getExpToNextLevel() and would
        // over-count one whole level as soon as a future gun implementation enables progression.
        return Math.max(0, exp - getExp(level));
    }

    @Override
    default FireMode getFireMode(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        if (nbt != null && nbt.contains(GUN_FIRE_MODE_TAG)) {
            try {
                return FireMode.valueOf(nbt.getStringOr(GUN_FIRE_MODE_TAG, ""));
            } catch (IllegalArgumentException ignored) {
                return FireMode.UNKNOWN;
            }
        }
        return FireMode.UNKNOWN;
    }

    @Override
    default void setFireMode(ItemStack gun, @Nullable FireMode fireMode) {
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        if (fireMode != null) {
            nbt.putString(GUN_FIRE_MODE_TAG, fireMode.name());
            return;
        }
        nbt.putString(GUN_FIRE_MODE_TAG, FireMode.UNKNOWN.name());
    }

    @Override
    default int getCurrentAmmoCount(ItemStack gun) {
        // 纯读，不写回组件（见 ItemNbt.getTag / getAmmoCount）
        return cn.sh1rocu.tacz.util.ItemNbt.getAmmoCount(gun);
    }

    @Override
    default void setCurrentAmmoCount(ItemStack gun, int ammoCount) {
        // 26.1.2：用 CustomData.update 保证写回组件；避免 getOrCreateTag 链路在部分路径丢更新
        cn.sh1rocu.tacz.util.ItemNbt.setAmmoCount(gun, Math.max(ammoCount, 0));
    }

    @Override
    default void reduceCurrentAmmoCount(ItemStack gun) {
        // 只在不使用背包直读的情况下减少 AmmoCount；原子 -1，避免 get-then-set 竞态卡弹
        if (!useInventoryAmmo(gun)) {
            cn.sh1rocu.tacz.util.ItemNbt.reduceAmmoCount(gun);
        }
    }

    @Override
    @Nullable
    default CompoundTag getAttachmentTag(ItemStack gun, AttachmentType type) {
        if (!allowAttachmentType(gun, type)) {
            return null;
        }
        CompoundTag nbt = ItemNbt.readTag(gun);
        String key = GUN_ATTACHMENT_BASE + type.name();
        if (nbt == null || !nbt.contains(key)) {
            return null;
        }
        CompoundTag allItemStackTag = nbt.getCompoundOrEmpty(key).copy();
        if (allItemStackTag.contains("tag")) {
            return allItemStackTag.getCompoundOrEmpty("tag");
        }
        CompoundTag components = allItemStackTag.getCompoundOrEmpty("components");
        CompoundTag customData = components.getCompoundOrEmpty("minecraft:custom_data");
        if (customData.contains(AttachmentItemDataAccessor.ATTACHMENT_ID_TAG)) {
            return customData;
        }
        return null;
    }

    @Override
    default void setAttachmentTag(ItemStack gun, AttachmentType type, CompoundTag attachmentTag) {
        if (!allowAttachmentType(gun, type) || attachmentTag == null) {
            return;
        }
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        String key = GUN_ATTACHMENT_BASE + type.name();
        if (!nbt.contains(key)) {
            return;
        }
        CompoundTag stackTag = nbt.getCompoundOrEmpty(key);
        if (stackTag.contains("tag")) {
            stackTag.put("tag", attachmentTag.copy());
        } else {
            CompoundTag components = stackTag.getCompoundOrEmpty("components");
            components.put("minecraft:custom_data", attachmentTag.copy());
            stackTag.put("components", components);
        }
        nbt.put(key, stackTag);
    }

    @Override
    default int getScopeZoomNumber(ItemStack gun) {
        CompoundTag scopeTag = peekAttachmentTag(gun, AttachmentType.SCOPE);
        if (scopeTag != null) {
            return Math.max(0, AttachmentItemDataAccessor.getZoomNumberFromTag(scopeTag));
        }
        CompoundTag tag = ItemNbt.readTag(gun);
        return tag == null ? 0 : Math.max(0, tag.getIntOr(BUILTIN_SCOPE_ZOOM_NUMBER_TAG, 0));
    }

    @Override
    default void setScopeZoomNumber(ItemStack gun, int zoomNumber) {
        int safeZoom = Math.max(0, zoomNumber);
        CompoundTag scopeTag = getAttachmentTag(gun, AttachmentType.SCOPE);
        if (scopeTag != null) {
            AttachmentItemDataAccessor.setZoomNumberToTag(scopeTag, safeZoom);
            setAttachmentTag(gun, AttachmentType.SCOPE, scopeTag);
            return;
        }
        if (!DefaultAssets.isEmptyAttachmentId(getBuiltInAttachmentId(gun, AttachmentType.SCOPE))) {
            ItemNbt.getOrCreateTag(gun).putInt(BUILTIN_SCOPE_ZOOM_NUMBER_TAG, safeZoom);
        }
    }

    @Override
    @NotNull
    default ItemStack getBuiltinAttachment(ItemStack gun, AttachmentType type) {
        if (isBridgeRebuiltGun(gun)) {
            return ItemStack.EMPTY;
        }
        IGun iGun = IGun.getIGunOrNull(gun);
        if (iGun == null) {
            return ItemStack.EMPTY;
        }
        CommonGunIndex index = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun)).orElse(null);
        if (index != null) {
            var builtin = index.getGunData().getBuiltInAttachments();
            if (builtin.containsKey(type)) {
                return AttachmentItemBuilder.create().setId(builtin.get(type)).build();
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    @Nonnull
    default ItemStack getAttachment(ItemStack gun, AttachmentType type) {
        if (!allowAttachmentType(gun, type)) {
            return ItemStack.EMPTY;
        }
        CustomData data = gun.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return GunStackCache.attachment(data, type.ordinal(), () -> decodeAttachment(gun, type));
    }

    private static ItemStack decodeAttachment(ItemStack gun, AttachmentType type) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        String key = GUN_ATTACHMENT_BASE + type.name();
        if (nbt == null || !nbt.contains(key)) {
            return ItemStack.EMPTY;
        }
        CompoundTag attachmentTag = nbt.getCompoundOrEmpty(key);
        ItemStack decoded = ItemNbt.load(attachmentTag);
        if (!decoded.isEmpty()) {
            return decoded;
        }
        Identifier attachmentId = findAttachmentId(attachmentTag);
        return DefaultAssets.isEmptyAttachmentId(attachmentId)
                ? ItemStack.EMPTY
                : AttachmentItemBuilder.create().setId(attachmentId).build();
    }

    private static Identifier findAttachmentId(CompoundTag itemStackTag) {
        CompoundTag components = itemStackTag.getCompoundOrEmpty("components");
        CompoundTag customData = components.getCompoundOrEmpty("minecraft:custom_data");
        Identifier id = AttachmentItemDataAccessor.getAttachmentIdFromTag(customData);
        if (!DefaultAssets.isEmptyAttachmentId(id)) {
            return id;
        }
        CompoundTag legacyTag = itemStackTag.getCompoundOrEmpty("tag");
        return AttachmentItemDataAccessor.getAttachmentIdFromTag(legacyTag);
    }

    @Override
    @NotNull
    default Identifier getBuiltInAttachmentId(ItemStack gun, AttachmentType type) {
        if (isBridgeRebuiltGun(gun)) {
            return DefaultAssets.EMPTY_ATTACHMENT_ID;
        }
        IGun iGun = IGun.getIGunOrNull(gun);
        if (iGun == null) {
            return DefaultAssets.EMPTY_ATTACHMENT_ID;
        }
        CommonGunIndex index = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun)).orElse(null);
        if (index != null) {
            var builtin = index.getGunData().getBuiltInAttachments();
            if (builtin.containsKey(type)) {
                return builtin.get(type);
            }
        }
        return DefaultAssets.EMPTY_ATTACHMENT_ID;
    }

    /** 枪包数据是否给这把枪声明了内置镜（不管当前物品是否认它）。 */
    private boolean packDeclaresBuiltInScope(ItemStack gun) {
        IGun iGun = IGun.getIGunOrNull(gun);
        if (iGun == null) {
            return false;
        }
        return TimelessAPI.getCommonGunIndex(iGun.getGunId(gun))
                .map(index -> index.getGunData().getBuiltInAttachments().containsKey(AttachmentType.SCOPE))
                .orElse(false);
    }

    default boolean isBridgeRebuiltGun(ItemStack gun) {
        CompoundTag tag = ItemNbt.readTag(gun);
        return tag != null && tag.getBooleanOr(BRIDGE_REBUILT_MARKER, false);
    }
    @Override
    @Nonnull
    default Identifier getAttachmentId(ItemStack gun, AttachmentType type) {
        CompoundTag attachmentTag = peekAttachmentTag(gun, type);
        if (attachmentTag != null) {
            return AttachmentItemDataAccessor.getAttachmentIdFromTag(attachmentTag);
        }
        return DefaultAssets.EMPTY_ATTACHMENT_ID;
    }

    /**
     * 只读查看配件的自定义数据，不拷贝。返回值不要修改。
     */
    @Nullable
    private CompoundTag peekAttachmentTag(ItemStack gun, AttachmentType type) {
        if (!allowAttachmentType(gun, type)) {
            return null;
        }
        CompoundTag nbt = ItemNbt.readTag(gun);
        String key = GUN_ATTACHMENT_BASE + type.name();
        if (nbt == null || !nbt.contains(key)) {
            return null;
        }
        CompoundTag allItemStackTag = nbt.getCompoundOrEmpty(key);
        if (allItemStackTag.contains("tag")) {
            return allItemStackTag.getCompoundOrEmpty("tag");
        }
        CompoundTag customData = allItemStackTag.getCompoundOrEmpty("components").getCompoundOrEmpty("minecraft:custom_data");
        return customData.contains(AttachmentItemDataAccessor.ATTACHMENT_ID_TAG) ? customData : null;
    }

    @Override
    default void installAttachment(@Nonnull ItemStack gun, @Nonnull ItemStack attachment) {
        if (!allowAttachment(gun, attachment)) {
            return;
        }
        IAttachment iAttachment = IAttachment.getIAttachmentOrNull(attachment);
        if (iAttachment == null) {
            return;
        }
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        String key = GUN_ATTACHMENT_BASE + iAttachment.getType(attachment).name();
        CompoundTag attachmentTag = ItemNbt.save(attachment);
        nbt.put(key, attachmentTag);
    }

    @Override
    default void unloadAttachment(@Nonnull ItemStack gun, AttachmentType type) {
        if (!allowAttachmentType(gun, type)) {
            return;
        }
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        String key = GUN_ATTACHMENT_BASE + type.name();
        CompoundTag attachmentTag = ItemNbt.save(ItemStack.EMPTY);
        nbt.put(key, attachmentTag);
    }

    @Override
    default float getAimingZoom(ItemStack gunItem) {
        float cs2 = com.tacz.guns.cs2data.Cs2Match.zoom(getGunId(gunItem), getScopeZoomNumber(gunItem));
        if (cs2 > 0.0f) return cs2;
        if (isBridgeRebuiltGun(gunItem)
                && DefaultAssets.isEmptyAttachmentId(getAttachmentId(gunItem, AttachmentType.SCOPE))
                && packDeclaresBuiltInScope(gunItem)) {
            // 枪包把镜做成了内置件（AWP 等），而 Bridge 代理枪不带内置件：这把枪此刻没有任何瞄具，
            // 不能放大。其余没装镜的枪照常用机瞄倍率（与原版 TACZ 一致）。
            return 1.0f;
        }
        float zoom = 1;
        Identifier scopeId = this.getAttachmentId(gunItem, AttachmentType.SCOPE);
        if (scopeId.equals(DefaultAssets.EMPTY_ATTACHMENT_ID)) {
            scopeId = getBuiltInAttachmentId(gunItem, AttachmentType.SCOPE);
        }
        if (!DefaultAssets.isEmptyAttachmentId(scopeId)) {
            int zoomNumber = getScopeZoomNumber(gunItem);
            float[] zooms = TimelessAPI.getClientAttachmentIndex(scopeId).map(ClientAttachmentIndex::getZoom).orElse(null);
            if (zooms != null && zooms.length > 0) {
                zoom = zooms[Math.floorMod(zoomNumber, zooms.length)];
            }
        } else {
            zoom = TimelessAPI.getGunDisplay(gunItem).map(GunDisplayInstance::getIronZoom).orElse(1f);
        }
        return zoom;
    }

    @Override
    default boolean hasBulletInBarrel(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt != null && nbt.contains(GUN_HAS_BULLET_IN_BARREL) && nbt.getBooleanOr(GUN_HAS_BULLET_IN_BARREL, false);
    }

    @Override
    default void setBulletInBarrel(ItemStack gun, boolean bulletInBarrel) {
        // 与弹药计数一样走 CustomData.update，保证写回组件
        cn.sh1rocu.tacz.util.ItemNbt.setBulletInBarrel(gun, bulletInBarrel);
    }

    @Override
    default boolean hasCustomLaserColor(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt != null && nbt.contains(LASER_COLOR_TAG);
    }

    @Override
    default int getLaserColor(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        if (nbt == null || !nbt.contains(LASER_COLOR_TAG)) {
            return 0xFF0000;
        }
        return nbt.getIntOr(LASER_COLOR_TAG, 0);
    }

    @Override
    default void setLaserColor(ItemStack gun, int color) {
        CompoundTag nbt = ItemNbt.getOrCreateTag(gun);
        nbt.putInt(LASER_COLOR_TAG, color);
    }

    /**
     * Heat Data
     */
    @Override
    default boolean hasHeatData(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt != null && nbt.contains(GUN_OVERHEAT_TAG);
    }

    @Override
    default boolean isOverheatLocked(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        return nbt != null && nbt.getBooleanOr(GUN_OVERHEAT_LOCK_TAG, false);
    }

    @Override
    default void setOverheatLocked(ItemStack gun, boolean locked) {
        ItemNbt.getOrCreateTag(gun).putBoolean(GUN_OVERHEAT_LOCK_TAG, locked);
    }

    @Override
    default float getHeatAmount(ItemStack gun) {
        CompoundTag nbt = ItemNbt.readTag(gun);
        if (nbt != null && nbt.contains(GUN_OVERHEAT_TAG)) {
            return nbt.getFloatOr(GUN_OVERHEAT_TAG, 0F);
        }
        return 0f;
    }

    @Override
    default void setHeatAmount(ItemStack gun, float amount) {
        ItemNbt.getOrCreateTag(gun).putFloat(GUN_OVERHEAT_TAG, amount >= 0 ? amount : 0f);
    }

    @Override
    default float lerpRPM(ItemStack gun) {
        return TimelessAPI.getCommonGunIndex(getGunId(gun))
                .map(index -> index.getGunData().getHeatData())
                .map(heatData -> {
                    float heatPercentage = (getHeatAmount(gun) / heatData.getHeatMax());
                    return Mth.lerp(heatPercentage, heatData.getMinRpmMod(), heatData.getMaxRpmMod());
                }).orElse(1f);
    }

    @Override
    default float lerpInaccuracy(ItemStack gun) {
        return TimelessAPI.getCommonGunIndex(getGunId(gun))
                .map(index -> index.getGunData().getHeatData())
                .map(heatData -> {
                    float heatPercentage = (getHeatAmount(gun) / heatData.getHeatMax());
                    return Mth.lerp(heatPercentage, heatData.getMinInaccuracy(), heatData.getMaxInaccuracy());
                }).orElse(1f);
    }
}
