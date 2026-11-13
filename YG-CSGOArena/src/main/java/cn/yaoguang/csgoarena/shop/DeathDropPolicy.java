package cn.yaoguang.csgoarena.shop;

/**
 * Competitive death drops: primary + every throwable + C4 + defuse kit.
 * The pistol drops only when the player carried no primary (CS2 drops the
 * best weapon). Knife and armor stay on the corpse inventory.
 */
public final class DeathDropPolicy {
    private DeathDropPolicy() {}

    public static boolean shouldDrop(String shopType, LoadoutSlot slot) {
        return shouldDrop(shopType, slot, true);
    }

    /** @param carriesPrimary whether the dead player had a primary weapon */
    public static boolean shouldDrop(String shopType, LoadoutSlot slot, boolean carriesPrimary) {
        if (shopType == null) return false;
        if (DefuseKitPolicy.shouldDropOnDeath(shopType)) return true;
        if ("throwable".equals(shopType)) return true;
        if (!"gun".equals(shopType)) return false;
        return slot == LoadoutSlot.PRIMARY || (slot == LoadoutSlot.SECONDARY && !carriesPrimary);
    }
}
