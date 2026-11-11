package cn.yaoguang.csgoarena.shop;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;

/**
 * Freeze-time shop opener given only to players inside a live match.
 * Inspired by WarZBombDefuse's {@code shop_open} item, implemented with Arena PDC.
 */
public final class ShopOpenItem {

    public static final String PDC_KEY = "shop_open";
    public static final int DEFAULT_SLOT = 8;

    private ShopOpenItem() {}

    public static NamespacedKey key(Plugin plugin) {
        return new NamespacedKey(plugin, PDC_KEY);
    }

    public static ItemStack create(Plugin plugin, Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material == null ? Material.EMERALD : material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name == null || name.isBlank() ? "§a装备菜单" : name.replace('&', '§'));
            meta.setLore(lore == null || lore.isEmpty()
                    ? List.of("§7仅冻结阶段可用", "§e右键打开购买菜单")
                    : lore);
            meta.getPersistentDataContainer().set(key(plugin), PersistentDataType.BYTE, (byte) 1);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public static boolean isShopOpenItem(Plugin plugin, ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(key(plugin), PersistentDataType.BYTE);
    }

    public static void give(Player player, Plugin plugin, int slot, ItemStack item) {
        if (player == null || !player.isOnline() || item == null) return;
        remove(player, plugin);
        int target = slot < 0 ? DEFAULT_SLOT : slot;
        if (target < player.getInventory().getSize()) {
            ItemStack current = player.getInventory().getItem(target);
            if (current == null || current.getType().isAir()) {
                player.getInventory().setItem(target, item);
                return;
            }
        }
        player.getInventory().addItem(item);
    }

    public static void remove(Player player, Plugin plugin) {
        if (player == null || !player.isOnline()) return;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (isShopOpenItem(plugin, inv.getItem(i))) inv.setItem(i, null);
        }
        if (isShopOpenItem(plugin, inv.getItemInOffHand())) inv.setItemInOffHand(null);
    }
}
