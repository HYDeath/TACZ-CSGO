package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Match-inventory keep rules: kit-tagged CSGO items plus shop opener / defuse kit.
 */
public final class ArenaMatchInventory {
    private ArenaMatchInventory() {}

    public static boolean keep(ItemStack item, WeaponGiverPort giver, Plugin plugin) {
        if (item == null || item.getType().isAir()) return true;
        return isArenaItem(item, giver, plugin);
    }

    /** Kit, shop opener or defuse kit — anything Arena must strip on exit. A C4 without the mark of the kit is the player's own. */
    public static boolean isArenaItem(ItemStack item, WeaponGiverPort giver, Plugin plugin) {
        if (item == null || item.getType().isAir()) return false;
        if (giver != null && giver.isArenaKitItem(item)) return true;
        if (plugin != null && ShopOpenItem.isShopOpenItem(plugin, item)) return true;
        return isDefuseKit(item, plugin);
    }

    public static boolean isDefuseKit(ItemStack item, Plugin plugin) {
        if (item == null || item.getType() != Material.SHEARS || !item.hasItemMeta() || plugin == null) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer()
                .has(new NamespacedKey(plugin, "defuse_kit"), PersistentDataType.BYTE);
    }
}
