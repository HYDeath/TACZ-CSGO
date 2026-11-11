package cn.yaoguang.csgoarena.service;

/** Pure rules for the shared backpack lease. No Bukkit types. */
public final class InventoryLeasePolicy {
    private InventoryLeasePolicy() {}

    public static boolean shouldCapture(boolean alreadyLeased, boolean foreignZoneActive) {
        return !alreadyLeased && !foreignZoneActive;
    }

    public static boolean shouldRestore(boolean weOwn, boolean otherZonesRemain) {
        return weOwn && !otherZonesRemain;
    }
}
