package com.tacz.guns.item;

import cn.sh1rocu.tacz.util.ItemNbt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

public enum GunTooltipPart {
    DESCRIPTION,
    AMMO_INFO,
    BASE_INFO,
    EXTRA_DAMAGE_INFO,
    UPGRADES_TIP,
    PACK_INFO;

    private final int mask = 1 << this.ordinal();

    public int getMask() {
        return this.mask;
    }

    public static int getHideFlags(ItemStack stack) {
        CompoundTag tag = ItemNbt.getTag(stack);
        if (tag != null && tag.contains("HideFlags")) {
            return tag.getIntOr("HideFlags", 0);
        }
        return /*stack.getItem().getDefaultTooltipHideFlags(stack)*/ 0;
    }

    public static void setHideFlags(ItemStack stack, int mask) {
        ItemNbt.getOrCreateTag(stack).putInt("HideFlags", mask);
    }
}
