package cn.yaoguang.csgoarena.shop;

/**
 * Competitive death drops: primary + every throwable + C4 + defuse kit.
 * Pistol, knife, and armor stay on the corpse inventory.
 */
public final class DeathDropPolicy {
    private DeathDropPolicy() {}

    public static boolean shouldDrop(String shopType, LoadoutSlot slot) {
        if (shopType == null) return false;
        if (DefuseKitPolicy.shouldDropOnDeath(shopType)) return true;
        if ("throwable".equals(shopType)) return true;
        return "gun".equals(shopType) && slot == LoadoutSlot.PRIMARY;
    }
}
