package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;

/**
 * Match-only kevlar vest / helmet. Tagged so Bridge can reduce gun damage and
 * kit teardown can strip them without touching survival armor.
 */
public final class ArenaArmorItems {
    public static final String VEST_TOKEN = "KEVLAR";
    public static final String HELMET_TOKEN = "KEVLAR_HELMET";
    /** Written by the Bridge as hits wear the vest down ({@code yg_arena:armor_value}). */
    public static final String VALUE_KEY = "armor_value";
    public static final int FULL_ARMOR = 100;

    private static final Color VEST_COLOR = Color.fromRGB(36, 40, 44);
    private static final Color HELMET_COLOR = Color.fromRGB(48, 52, 56);

    private ArenaArmorItems() {}

    public static ItemStack vest(Plugin plugin) {
        return create(Material.LEATHER_CHESTPLATE, VEST_COLOR, "§7凯夫拉护甲",
                List.of("§8身体中弹减伤，护甲值会被打掉", "§7不保护头部"), WeaponGiverPort.ARMOR_VEST, plugin);
    }

    public static ItemStack helmet(Plugin plugin) {
        return create(Material.LEATHER_HELMET, HELMET_COLOR, "§7凯夫拉头盔",
                List.of("§8爆头减伤", "§7需配合护甲"), WeaponGiverPort.ARMOR_HELMET, plugin);
    }

    public static boolean isVest(ItemStack item) {
        return WeaponGiverPort.ARMOR_VEST.equals(readToken(item));
    }

    /** Armor points left on a vest: 0 for anything else, 100 on a vest that was never hit. */
    public static int armorValue(ItemStack item) {
        if (!isVest(item)) return 0;
        Integer stored = item.getItemMeta().getPersistentDataContainer().get(
                new NamespacedKey(WeaponGiverPort.ARENA_KIT_NAMESPACE, VALUE_KEY), PersistentDataType.INTEGER);
        return stored == null ? FULL_ARMOR : Math.max(0, Math.min(FULL_ARMOR, stored));
    }

    /** A worn vest may be bought again; a full one may not. */
    public static boolean isFullVest(ItemStack item) {
        return armorValue(item) >= FULL_ARMOR;
    }

    public static boolean isHelmet(ItemStack item) {
        return WeaponGiverPort.ARMOR_HELMET.equals(readToken(item));
    }

    public static String shopToken(ItemStack item) {
        String token = readToken(item);
        if (WeaponGiverPort.ARMOR_VEST.equals(token)) return VEST_TOKEN;
        if (WeaponGiverPort.ARMOR_HELMET.equals(token)) return HELMET_TOKEN;
        return null;
    }

    public static String readToken(ItemStack item) {
        if (ItemStacks.isEmpty(item) || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;
        return meta.getPersistentDataContainer().get(armorKey(), PersistentDataType.STRING);
    }

    private static ItemStack create(Material material, Color color, String name,
                                    List<String> lore, String token, Plugin plugin) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore);
            meta.setUnbreakable(true);
            addFlag(meta, "HIDE_ATTRIBUTES");
            addFlag(meta, "HIDE_UNBREAKABLE");
            if (meta instanceof LeatherArmorMeta leather) {
                leather.setColor(color);
                addFlag(leather, "HIDE_DYE");
            }
            meta.getPersistentDataContainer().set(kitKey(), PersistentDataType.BYTE, (byte) 1);
            meta.getPersistentDataContainer().set(armorKey(), PersistentDataType.STRING, token);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private static void addFlag(ItemMeta meta, String flagName) {
        try {
            meta.addItemFlags(ItemFlag.valueOf(flagName));
        } catch (IllegalArgumentException ignored) {
        }
    }

    private static NamespacedKey kitKey() {
        return new NamespacedKey(WeaponGiverPort.ARENA_KIT_NAMESPACE, WeaponGiverPort.ARENA_KIT_KEY);
    }

    private static NamespacedKey armorKey() {
        return new NamespacedKey(WeaponGiverPort.ARENA_KIT_NAMESPACE, WeaponGiverPort.ARENA_ARMOR_KEY);
    }
}
