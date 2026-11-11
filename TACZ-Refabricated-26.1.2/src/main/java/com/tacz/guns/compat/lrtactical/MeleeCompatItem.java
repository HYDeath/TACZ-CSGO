package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.item.ModernKineticGunItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public final class MeleeCompatItem extends ModernKineticGunItem {
    public static final String TYPE_NAME = "lrtactical:normal";
    public static final String MELEE_ID_TAG = "LRTacticalMeleeId";
    public static final String UPSTREAM_MELEE_ID_TAG = "MeleeWeaponId";

    public MeleeCompatItem(Properties properties) {
        super(properties);
    }

    @Override
    public Identifier getGunId(ItemStack stack) {
        CompoundTag tag = ItemNbt.readTag(stack);
        if (tag == null) return DefaultAssets.EMPTY_GUN_ID;
        String rawId = tag.getStringOr(MELEE_ID_TAG, "");
        if (rawId.isBlank()) rawId = tag.getStringOr(UPSTREAM_MELEE_ID_TAG, "");
        Identifier id = Identifier.tryParse(rawId);
        return id == null ? DefaultAssets.EMPTY_GUN_ID : id;
    }

    @Override
    public void setGunId(ItemStack stack, Identifier id) {
        if (id != null) ItemNbt.getOrCreateTag(stack).putString(MELEE_ID_TAG, id.toString());
    }

    @Override
    public Identifier getGunDisplayId(ItemStack stack) {
        return MeleeCompatIdResolver.canonicalize(getGunId(stack));
    }

    @Override
    public Component getName(ItemStack stack) {
        MeleeCompatData data = CommonAssetsManager.get().getMeleeIndex(getGunId(stack));
        if (data != null && data.name() != null && !data.name().isBlank()) {
            return Component.translatable(data.name());
        }
        return Component.translatable("item.lrtactical.melee");
    }

    public static boolean isCompatItem(ItemStack stack) {
        return stack.getItem() instanceof MeleeCompatItem;
    }

    public static boolean isCompatStack(ItemStack stack) {
        return isCompatItem(stack)
                && CommonAssetsManager.get().getMeleeIndex(((MeleeCompatItem) stack.getItem()).getGunId(stack)) != null;
    }
}
