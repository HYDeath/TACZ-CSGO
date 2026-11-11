package cn.yaoguang.csgoarena.shop;

import org.bukkit.inventory.ItemStack;

/** 1.20.5+ empty armor/hotbar slots are AIR stacks, not {@code null}. */
public final class ItemStacks {
    private ItemStacks() {}

    public static boolean isEmpty(ItemStack item) {
        return item == null || item.getType().isAir() || item.getAmount() <= 0;
    }

    public static boolean isPresent(ItemStack item) {
        return !isEmpty(item);
    }
}
