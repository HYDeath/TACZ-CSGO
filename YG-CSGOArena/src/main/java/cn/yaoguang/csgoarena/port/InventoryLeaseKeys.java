package cn.yaoguang.csgoarena.port;

import org.bukkit.NamespacedKey;

/** Shared PDC contract so Duels / Practice can check the lease without compiling against Arena. */
public final class InventoryLeaseKeys {
    public static final String NAMESPACE = "yg-inventory";
    public static final String OWNER = "owner";

    private InventoryLeaseKeys() {}

    public static NamespacedKey ownerKey() {
        return NamespacedKey.fromString(NAMESPACE + ":" + OWNER);
    }
}
