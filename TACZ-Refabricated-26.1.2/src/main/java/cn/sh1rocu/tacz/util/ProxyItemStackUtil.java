package cn.sh1rocu.tacz.util;

import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IBlock;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.api.item.nbt.AmmoItemDataAccessor;
import com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.network.message.ClientMessageLaserColor;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.List;

public final class ProxyItemStackUtil {
    private static final String PROXY_TYPE_TAG = "TaczBridgeProxyType";
    private static final String TYPE_GUN = "gun";
    private static final String TYPE_ATTACHMENT = "attachment";
    private static final String TYPE_MELEE = "melee";
    private static final String TYPE_THROWABLE = "throwable";
    private static final String TYPE_AMMO = "ammo";
    private static final String TYPE_BLOCK = "block";

    private ProxyItemStackUtil() {
    }

    /**
     * Whether the server runs this mod itself and so has our items: a Fabric server, or the world of one player.
     * It would take a piece of paper for what it is, and refuse every shot. Only there somebody listens to the colour
     * of a laser; the Bridge must never do that, or guns go to a server that cannot read them.
     */
    public static boolean serverHasOurItems() {
        return ClientPlayNetworking.canSend(ClientMessageLaserColor.TYPE.payloadType());
    }

    public static ItemStack toProxyIfNeeded(ItemStack stack) {
        if (stack.isEmpty() || serverHasOurItems()) return stack;
        stack = proxyNestedContainers(stack);

        CompoundTag existingTag = ItemNbt.getTag(stack);
        if (existingTag != null && existingTag.getBooleanOr(IGun.VANILLA_PROXY_MARKER, false)) {
            return stack;
        }

        if (stack.getItem() instanceof IAmmo ammoItem) {
            ItemStack proxy = toTypedProxy(stack, TYPE_AMMO, "AmmoId", ammoItem.getAmmoId(stack));
            copyTagIfPresent(existingTag, ItemNbt.getOrCreateTag(proxy), AmmoItemDataAccessor.AMMO_GUN_TAG);
            return proxy;
        }

        if (stack.getItem() instanceof IAttachment attachmentItem) {
            Identifier attachmentId = attachmentItem.getAttachmentId(stack);
            ItemStack proxy = toTypedProxy(stack, TYPE_ATTACHMENT,
                    AttachmentItemDataAccessor.ATTACHMENT_ID_TAG, attachmentId);
            CompoundTag proxyTag = ItemNbt.getOrCreateTag(proxy);
            proxyTag.putString("AttachmentType", attachmentItem.getType(stack).name());
            copyTagIfPresent(existingTag, proxyTag, AttachmentItemDataAccessor.SKIN_ID_TAG);
            copyTagIfPresent(existingTag, proxyTag, AttachmentItemDataAccessor.ZOOM_NUMBER_TAG);
            copyTagIfPresent(existingTag, proxyTag, AttachmentItemDataAccessor.LASER_COLOR_TAG);
            return proxy;
        }

        if (stack.getItem() instanceof MeleeCompatItem meleeItem) {
            return toTypedProxy(stack, TYPE_MELEE, MeleeCompatItem.MELEE_ID_TAG,
                    meleeItem.getGunId(stack));
        }

        if (stack.getItem() instanceof ThrowableCompatItem throwableItem) {
            return toTypedProxy(stack, TYPE_THROWABLE,
                    ThrowableCompatItem.THROWABLE_ID_TAG, throwableItem.getThrowableId(stack));
        }

        if (stack.getItem() instanceof IBlock blockItem) {
            ItemStack proxy = toTypedProxy(stack, TYPE_BLOCK, "BlockId", blockItem.getBlockId(stack));
            if (proxy != stack) {
                CompoundTag proxyTag = ItemNbt.getOrCreateTag(proxy);
                Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
                String physicalType = switch (itemId.toString()) {
                    case "tacz:gun_smith_table" -> "tacz:gun_smith_table";
                    case "tacz:workbench_a" -> "tacz:workbench_a";
                    case "tacz:workbench_b" -> "tacz:workbench_b";
                    case "tacz:workbench_c" -> "tacz:workbench_c";
                    default -> "";
                };
                if (!physicalType.isEmpty()) proxyTag.putString("WorkbenchType", physicalType);
            }
            return proxy;
        }

        if (!(stack.getItem() instanceof AbstractGunItem)) {
            return stack;
        }

        IGun iGun = IGun.getIGunOrNull(stack);
        if (iGun == null) return stack;

        Identifier gunId = iGun.getGunId(stack);
        int ammo = iGun.getCurrentAmmoCount(stack);
        FireMode fireMode = iGun.getFireMode(stack);
        boolean inBarrel = iGun.hasBulletInBarrel(stack);
        String fireModeStr = (fireMode != null && fireMode != FireMode.UNKNOWN)
                ? fireMode.name() : "AUTO";

        ItemStack proxy = new ItemStack(Items.PAPER, stack.getCount());
        CompoundTag tag = ItemNbt.getOrCreateTag(proxy);
        tag.putBoolean(IGun.VANILLA_PROXY_MARKER, true);
        tag.putString(PROXY_TYPE_TAG, TYPE_GUN);
        tag.putString("GunId", gunId.toString());
        tag.putString("GunDisplayId", iGun.getGunDisplayId(stack).toString());
        tag.putInt("GunCurrentAmmoCount", ammo);
        tag.putString("GunFireMode", fireModeStr);
        tag.putBoolean("HasBulletInBarrel", inBarrel);
        tag.putBoolean(GunItemDataAccessor.GUN_ATTACHMENT_LOCK, iGun.hasAttachmentLock(stack));
        tag.putInt("GunMaxDurability", stack.getOrDefault(DataComponents.MAX_DAMAGE, 1000));
        tag.putInt("GunDurability", stack.getOrDefault(DataComponents.DAMAGE, 0));
        copyTagIfPresent(existingTag, tag, "YGEnchantments");
        copyTagIfPresent(existingTag, tag, "PublicBukkitValues");
        copyTagIfPresent(existingTag, tag, "GunInstanceId");
        copyDisplayComponents(stack, proxy);
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            copyTagIfPresent(existingTag, tag, GunItemDataAccessor.GUN_ATTACHMENT_BASE + type.name());
        }
        proxy.set(DataComponents.CUSTOM_MODEL_DATA,
                new CustomModelData(List.of(1.0f), List.of(), List.of(), List.of()));
        return proxy;
    }

    private static void copyDisplayComponents(ItemStack source, ItemStack target) {
        copyComponent(source, target, DataComponents.CUSTOM_NAME);
        copyComponent(source, target, DataComponents.LORE);
        copyComponent(source, target, DataComponents.ENCHANTMENTS);
        copyComponent(source, target, DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
    }

    private static <T> void copyComponent(ItemStack source, ItemStack target,
                                          net.minecraft.core.component.DataComponentType<T> type) {
        T value = source.get(type);
        if (value != null) target.set(type, value);
    }
    private static ItemStack toTypedProxy(ItemStack stack, String type, String idTag, Identifier id) {
        if (id == null) return stack;
        ItemStack proxy = new ItemStack(Items.PAPER, stack.getCount());
        CompoundTag tag = ItemNbt.getOrCreateTag(proxy);
        tag.putBoolean(IGun.VANILLA_PROXY_MARKER, true);
        tag.putString(PROXY_TYPE_TAG, type);
        tag.putString(idTag, id.toString());
        return proxy;
    }

    private static void copyTagIfPresent(CompoundTag source, CompoundTag target, String key) {
        if (source != null && source.get(key) != null) {
            target.put(key, source.get(key).copy());
        }
    }

    private static ItemStack proxyNestedContainers(ItemStack stack) {
        boolean changed = false;
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null && !bundle.isEmpty()) {
            List<ItemStack> items = bundle.itemCopyStream().map(ProxyItemStackUtil::toProxyIfNeeded).toList();
            if (!ItemStack.listMatches(bundle.itemCopyStream().toList(), items)) {
                stack = stack.copy();
                BundleContents.Mutable mutable = new BundleContents.Mutable(BundleContents.EMPTY);
                for (ItemStack item : items) {
                    if (!item.isEmpty()) mutable.tryInsert(item.copy());
                }
                stack.set(DataComponents.BUNDLE_CONTENTS, mutable.toImmutable());
                changed = true;
            }
        }
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            List<ItemStack> original = container.allItemsCopyStream().toList();
            List<ItemStack> proxied = original.stream().map(ProxyItemStackUtil::toProxyIfNeeded).toList();
            if (!ItemStack.listMatches(original, proxied)) {
                if (!changed) stack = stack.copy();
                stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(proxied));
            }
        }
        return stack;
    }

}
