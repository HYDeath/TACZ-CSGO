package com.tacz.guns.client.util;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.BlockItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.api.item.nbt.AmmoItemDataAccessor;
import com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import com.tacz.guns.api.item.nbt.IdentifierCache;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.client.resource.ClientIndexManager;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.resource.CommonAssetsManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * 客户端工具类：将 TaczBridgeProxy (minecraft:paper + TaczBridgeProxy:1b)
 * ItemStack 还原为真实 AbstractGunItem ItemStack。
 *
 * <p>服务端在玩家打开容器时会发送 ClientboundContainerSetContentPacket，
 * 其中玩家物品栏的枪械以 paper proxy 形式同步。此工具类在收包后
 * 将代理项恢复为客户端注册的真实枪械物品。
 */
@Environment(EnvType.CLIENT)
public final class ProxyGunRebuilder {
    private static final String PROXY_TYPE_TAG = "TaczBridgeProxyType";
    private static final String TYPE_GUN = "gun";
    private static final String TYPE_ATTACHMENT = "attachment";
    private static final String TYPE_MELEE = "melee";
    private static final String TYPE_THROWABLE = "throwable";
    private static final String TYPE_AMMO = "ammo";
    private static final String TYPE_BLOCK = "block";

    private ProxyGunRebuilder() {}

    /**
     * 遍历整个玩家物品栏（热键栏 0-8 + 主物品栏 9-35 + 盔甲槽 36-39 + 副手 40），
     * 把所有 TaczBridgeProxy 代理项就地还原为真实枪械 {@link ItemStack}。
     *
     * <p>这是所有 paper→枪 还原路径的唯一实现。收包 Mixin
     * （{@code InventorySyncProxyMixin}）与每-tick 扫描
     * （{@code MinecraftMixin#tick}）都委派到这里，确保
     * 打开容器 / 与方块交互 / 丢弃 / 捡物 等任何导致服务端下发
     * paper 代理的场景都能被覆盖，手中的枪不会残留为纸。
     *
     * <p>稳态开销可忽略：枪已是真枪时 {@link #tryRebuild} 第一步
     * marker 检查即返回同一引用，循环内不产生任何分配或写回。
     *
     * <p>弹药权威在服务端：代理纸里的 GunCurrentAmmoCount/HasBulletInBarrel 由 Bridge
     * 在开火/换弹后写好并同步下发，客户端一律照单还原，不再做本地弹药快照覆盖。
     *
     * @return 是否发生了至少一次还原（供调用方按需触发额外刷新）
     */
    public static boolean rebuildInventory(Inventory inv) {
        if (inv == null) return false;
        boolean changed = false;
        int size = inv.getContainerSize();
        for (int i = 0; i < size; i++) {
            ItemStack original = inv.getItem(i);
            ItemStack rebuilt = tryRebuild(original);
            if (rebuilt != original) {
                inv.setItem(i, rebuilt);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * 若 {@code stack} 是 TaczBridgeProxy，返回还原后的真实枪械 {@link ItemStack}；
     * 否则原样返回（相同引用）。
     *
     * <p>调用方可用引用相等性（{@code rebuilt != original}）判断是否发生了转换。
     */
    public static boolean rebuildPrioritySlots(Inventory inv) {
        if (inv == null) return false;
        boolean changed = false;
        int size = inv.getContainerSize();
        int hotbar = Math.min(9, size);
        for (int i = 0; i < hotbar; i++) {
            changed |= rebuildSlot(inv, i);
        }
        if (size > 40) {
            changed |= rebuildSlot(inv, 40);
        }
        return changed;
    }

    private static boolean rebuildSlot(Inventory inv, int slot) {
        ItemStack original = inv.getItem(slot);
        ItemStack rebuilt = tryRebuild(original);
        if (rebuilt != original) {
            inv.setItem(slot, rebuilt);
            return true;
        }
        return false;
    }

    public static ItemStack tryRebuild(ItemStack stack) {
        if (stack.isEmpty() || !ItemNbt.isVanillaProxy(stack)) return stack;

        CompoundTag tag = ItemNbt.getTag(stack);
        if (tag == null) return stack;

        String type = tag.getString(PROXY_TYPE_TAG).orElse("");
        if (!type.isEmpty()) {
            return switch (type) {
                case TYPE_BLOCK -> tryRebuildBlock(tag, stack);
                case TYPE_ATTACHMENT -> tryRebuildAttachment(tag, stack);
                case TYPE_THROWABLE -> tryRebuildThrowable(tag, stack);
                case TYPE_MELEE -> tryRebuildMelee(tag, stack);
                case TYPE_AMMO -> tryRebuildAmmo(tag, stack);
                case TYPE_GUN -> tryRebuildGun(tag, stack, false);
                default -> stack;
            };
        }

        // 旧代理没有 type，按唯一字段识别；只有 GunId 时先排除旧 melee 代理。
        String blockId = tag.getString("BlockId").orElse("");
        if (!blockId.isEmpty()) return tryRebuildBlockItem(blockId, "", stack);
        if (tag.contains(AttachmentItemDataAccessor.ATTACHMENT_ID_TAG)) {
            return tryRebuildAttachment(tag, stack);
        }
        if (hasThrowableId(tag)) return tryRebuildThrowable(tag, stack);
        if (tag.contains("AmmoId")) return tryRebuildAmmo(tag, stack);
        return tryRebuildGun(tag, stack, true);
    }

    private static ItemStack tryRebuildAmmo(CompoundTag tag, ItemStack original) {
        String id = tag.getString("AmmoId").orElse("");
        Identifier ammoId = parseIdentifier(id);
        if (ammoId == null) return original;
        ItemStack ammo = AmmoItemBuilder.create().setId(ammoId).setCount(original.getCount()).build();
        String gun = tag.getStringOr(AmmoItemDataAccessor.AMMO_GUN_TAG, "");
        if (!gun.isEmpty()) ItemNbt.getOrCreateTag(ammo).putString(AmmoItemDataAccessor.AMMO_GUN_TAG, gun);
        return ammo;
    }
    private static ItemStack tryRebuildGun(CompoundTag tag, ItemStack original, boolean allowLegacyMelee) {
        String gunIdStr = tag.getString("GunId").orElse("");
        if (gunIdStr.isEmpty()) return original;

        Identifier gunId = parseIdentifier(gunIdStr);
        if (gunId == null) return original;
        if (allowLegacyMelee && CommonAssetsManager.get().getMeleeIndex(gunId) != null) {
            return buildMelee(gunId, original);
        }

        IGun iGun = (IGun) ModItems.MODERN_KINETIC_GUN;
        ItemStack gun = new ItemStack(ModItems.MODERN_KINETIC_GUN, original.getCount());

        // 还原枪械状态
        iGun.setGunId(gun, gunId);

        // 客户端显示皮肤 ID（可选，缺省时由 TACZ 回退到默认皮肤）
        String displayIdStr = tag.getString("GunDisplayId").orElse("");
        if (!displayIdStr.isEmpty() && !displayIdStr.equals(gunIdStr)) {
            Identifier displayId = parseIdentifier(displayIdStr);
            if (displayId != null) {
                iGun.setGunDisplayId(gun, displayId);
            }
        }

        iGun.setCurrentAmmoCount(gun, tag.getIntOr("GunCurrentAmmoCount", 0));

        String fireModeStr = tag.getString("GunFireMode").orElse("");
        if (!fireModeStr.isEmpty()) {
            try {
                iGun.setFireMode(gun, FireMode.valueOf(fireModeStr));
            } catch (IllegalArgumentException ignored) { /* 保持物品默认值 */ }
        }

        iGun.setBulletInBarrel(gun, tag.getBooleanOr("HasBulletInBarrel", false));
        if (tag.contains(GunItemDataAccessor.GUN_ATTACHMENT_LOCK)) {
            iGun.setAttachmentLock(gun,
                    tag.getBooleanOr(GunItemDataAccessor.GUN_ATTACHMENT_LOCK, false));
        }

        int maxDurability = Math.max(1, tag.getIntOr("GunMaxDurability", 1000));
        int durability = Math.max(0, Math.min(tag.getIntOr("GunDurability", 0), maxDurability));
        gun.set(net.minecraft.core.component.DataComponents.MAX_DAMAGE, maxDurability);
        gun.set(net.minecraft.core.component.DataComponents.DAMAGE, durability);

        copyDisplayComponents(original, gun);
        CompoundTag gunTag = ItemNbt.getOrCreateTag(gun);
        gunTag.putBoolean(GunItemDataAccessor.BRIDGE_REBUILT_MARKER, true);
        copyTagIfPresent(tag, gunTag, "YGEnchantments");
        copyTagIfPresent(tag, gunTag, "PublicBukkitValues");
        copyTagIfPresent(tag, gunTag, "GunInstanceId");
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            copyTagIfPresent(tag, gunTag, GunItemDataAccessor.GUN_ATTACHMENT_BASE + type.name());
        }
        ClientIndexManager.warmUpItemForUse(gun);
        // YSM 兼容诊断（TACZ 侧地面真值，不依赖 YSM 的 -Dysm.taczCompatDiag，后者会被启动器当程序参数忽略）：
        // 记录代理纸最终还原出的真实 gunId。YSM 第三人称/其他玩家的持枪渲染唯一入口就是本方法
        // （经 TacCompat.rebuildProxyItem → ProxyGunRebuilder.tryRebuild）。若这里各枪 gunId 各不相同，
        // 说明还原正确、"全是 SCAR-L" 的根因在 YSM 侧读取；若这里就恒为 scar_l，则还原本身有误。
        TaczClientDiagnostics.infoEvery("ysm-rebuild", gunId.toString(), 2000,
                "rebuilt real gun gunId={} display={} marker={} item={}",
                gunId, iGun.getGunDisplayId(gun), true, gun.getItem());
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            ItemStack attachment = iGun.getAttachment(gun, type);
            if (!attachment.isEmpty()) {
                IAttachment attachmentItem = IAttachment.getIAttachmentOrNull(attachment);
                Identifier attachmentId = attachmentItem == null ? null : attachmentItem.getAttachmentId(attachment);
                TaczClientDiagnostics.infoOnce("proxy-attachment", gunId + ":" + type,
                        "rebuilt gun={} type={} attachment={} item={} count={}",
                        gunId, type, attachmentId, attachment.getItem(), attachment.getCount());
                ClientIndexManager.warmUpItemModel(attachment);
            }
        }

        return gun;
    }

    private static void copyDisplayComponents(ItemStack source, ItemStack target) {
        copyComponent(source, target, net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        copyComponent(source, target, net.minecraft.core.component.DataComponents.LORE);
        copyComponent(source, target, net.minecraft.core.component.DataComponents.ENCHANTMENTS);
        copyComponent(source, target, net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
    }

    private static <T> void copyComponent(ItemStack source, ItemStack target,
                                          net.minecraft.core.component.DataComponentType<T> type) {
        T value = source.get(type);
        if (value != null) target.set(type, value);
    }
    private static ItemStack tryRebuildAttachment(CompoundTag tag, ItemStack original) {
        String idStr = tag.getString(AttachmentItemDataAccessor.ATTACHMENT_ID_TAG).orElse("");
        Identifier attachmentId = parseIdentifier(idStr);
        if (attachmentId == null) return original;

        ItemStack attachment = AttachmentItemBuilder.create()
                .setId(attachmentId)
                .setCount(original.getCount())
                .build();
        IAttachment iAttachment = IAttachment.getIAttachmentOrNull(attachment);
        if (iAttachment == null) return original;

        if (tag.contains(AttachmentItemDataAccessor.ZOOM_NUMBER_TAG)) {
            iAttachment.setZoomNumber(attachment,
                    tag.getIntOr(AttachmentItemDataAccessor.ZOOM_NUMBER_TAG, 0));
        }
        if (tag.contains(AttachmentItemDataAccessor.LASER_COLOR_TAG)) {
            iAttachment.setLaserColor(attachment,
                    tag.getIntOr(AttachmentItemDataAccessor.LASER_COLOR_TAG, 0));
        }
        CompoundTag attachmentTag = ItemNbt.getOrCreateTag(attachment);
        copyTagIfPresent(tag, attachmentTag, AttachmentItemDataAccessor.SKIN_ID_TAG);
        return attachment;
    }

    private static ItemStack tryRebuildBlock(CompoundTag tag, ItemStack original) {
        String blockId = tag.getString("BlockId").orElse("");
        String workbenchType = tag.getString("WorkbenchType").orElse("");
        return blockId.isEmpty() ? original : tryRebuildBlockItem(blockId, workbenchType, original);
    }

    private static boolean hasThrowableId(CompoundTag tag) {
        return !tag.getString(ThrowableCompatItem.THROWABLE_ID_TAG).orElse("").isEmpty()
                || !tag.getString(ThrowableCompatItem.UPSTREAM_THROWABLE_ID_TAG).orElse("").isEmpty();
    }

    private static boolean hasMeleeId(CompoundTag tag) {
        return !tag.getString(MeleeCompatItem.MELEE_ID_TAG).orElse("").isEmpty()
                || !tag.getString(MeleeCompatItem.UPSTREAM_MELEE_ID_TAG).orElse("").isEmpty();
    }

    private static ItemStack tryRebuildMelee(CompoundTag tag, ItemStack original) {
        String idStr = tag.getString(MeleeCompatItem.MELEE_ID_TAG).orElse("");
        if (idStr.isEmpty()) idStr = tag.getString(MeleeCompatItem.UPSTREAM_MELEE_ID_TAG).orElse("");
        if (idStr.isEmpty()) idStr = tag.getString("GunId").orElse("");
        Identifier meleeId = parseIdentifier(idStr);
        if (meleeId == null || CommonAssetsManager.get().getMeleeIndex(meleeId) == null) return original;
        return buildMelee(meleeId, original);
    }

    private static ItemStack buildMelee(Identifier meleeId, ItemStack original) {
        return GunItemBuilder.create()
                .setId(meleeId)
                .setCount(original.getCount())
                .build();
    }

    /**
     * 将投掷物代理纸还原为真实 {@link ThrowableCompatItem} ItemStack。
     * 从 {@code LRTacticalThrowableId} 或回退到 {@code ThrowableId} 读取 ID。
     */
    private static ItemStack tryRebuildThrowable(CompoundTag tag, ItemStack original) {
        String idStr = tag.getString(ThrowableCompatItem.THROWABLE_ID_TAG).orElse("");
        if (idStr.isEmpty()) idStr = tag.getString(ThrowableCompatItem.UPSTREAM_THROWABLE_ID_TAG).orElse("");
        if (idStr.isEmpty()) return original;
        Identifier throwableId = parseIdentifier(idStr);
        if (throwableId == null) return original;
        ItemStack rebuilt = ModItems.LRTACTICAL_THROWABLE.createStack(throwableId);
        rebuilt.setCount(original.getCount());
        return rebuilt;
    }

    /**
     * 将工作台方块代理纸还原为真实工作台 {@link net.minecraft.world.item.Item}。
     * 支持 {@code tacz:gun_smith_table} 及 {@code workbench_a/b/c} 四种尺寸。
     */
    private static ItemStack tryRebuildBlockItem(String blockIdStr, String workbenchType,
                                                 ItemStack original) {
        Identifier blockId = parseIdentifier(blockIdStr);
        if (blockId == null) return original;
        var commonIndex = CommonAssetsManager.get().getBlockIndex(blockId);
        if (commonIndex != null) {
            return BlockItemBuilder.create(commonIndex.getBlock())
                    .setId(blockId).setCount(original.getCount()).build();
        }

        String physicalType = workbenchType.isEmpty() ? blockIdStr : workbenchType;
        net.minecraft.world.item.Item item = switch (physicalType) {
            case "tacz:gun_smith_table" -> ModItems.GUN_SMITH_TABLE;
            case "tacz:workbench_a"     -> ModItems.WORKBENCH_111;
            case "tacz:workbench_b"     -> ModItems.WORKBENCH_211;
            case "tacz:workbench_c"     -> ModItems.WORKBENCH_121;
            default                     -> null;
        };
        if (item == null) return original;
        return BlockItemBuilder.create(item).setId(blockId)
                .setCount(original.getCount()).build();
    }

    private static void copyTagIfPresent(CompoundTag source, CompoundTag target, String key) {
        if (source.get(key) != null) {
            target.put(key, source.get(key).copy());
        }
    }

    /**
     * 将 {@code "namespace:path"} 字符串解析为 {@link Identifier}；
     * 格式非法时返回 {@code null}。
     */
    @org.jetbrains.annotations.Nullable
    private static Identifier parseIdentifier(String str) {
        int colon = str.indexOf(':');
        if (colon <= 0 || colon == str.length() - 1) return null;
        return IdentifierCache.parse(str);
    }
}
