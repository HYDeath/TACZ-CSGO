package cn.yaoguang.taczbridge.crafting;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * The Chinese names of what the recipes ask for. The chat takes the materials from the game of the reader; the
 * screen of the table gets ready text, and the server has no language files.
 */
public final class IngredientNames {
    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("AMETHYST_BLOCK", "紫水晶块"),
            Map.entry("AMETHYST_SHARD", "紫水晶碎片"),
            Map.entry("ANCIENT_DEBRIS", "远古残骸"),
            Map.entry("BLACK_DYE", "黑色染料"),
            Map.entry("BLAZE_POWDER", "烈焰粉"),
            Map.entry("BLAZE_ROD", "烈焰棒"),
            Map.entry("BLUE_DYE", "蓝色染料"),
            Map.entry("BROWN_DYE", "棕色染料"),
            Map.entry("COAL", "煤炭"),
            Map.entry("COAL_BLOCK", "煤炭块"),
            Map.entry("COPPER_INGOT", "铜锭"),
            Map.entry("CRYING_OBSIDIAN", "哭泣的黑曜石"),
            Map.entry("CYAN_DYE", "青色染料"),
            Map.entry("DIAMOND", "钻石"),
            Map.entry("DRAGON_HEAD", "龙首"),
            Map.entry("ECHO_SHARD", "回响碎片"),
            Map.entry("EMERALD", "绿宝石"),
            Map.entry("EMERALD_BLOCK", "绿宝石块"),
            Map.entry("ENCHANTED_GOLDEN_APPLE", "附魔金苹果"),
            Map.entry("ENDER_EYE", "末影之眼"),
            Map.entry("END_CRYSTAL", "末地水晶"),
            Map.entry("FEATHER", "羽毛"),
            Map.entry("FIRE_CHARGE", "火焰弹"),
            Map.entry("GLASS", "玻璃"),
            Map.entry("GLASS_PANE", "玻璃板"),
            Map.entry("GLOWSTONE_DUST", "荧石粉"),
            Map.entry("GLOW_INK_SAC", "荧光墨囊"),
            Map.entry("GOLD_INGOT", "金锭"),
            Map.entry("GRAY_DYE", "灰色染料"),
            Map.entry("GREEN_DYE", "绿色染料"),
            Map.entry("GUNPOWDER", "火药"),
            Map.entry("HEART_OF_THE_SEA", "海洋之心"),
            Map.entry("HONEYCOMB", "蜜脾"),
            Map.entry("IRON_BLOCK", "铁块"),
            Map.entry("IRON_INGOT", "铁锭"),
            Map.entry("IRON_NUGGET", "铁粒"),
            Map.entry("LAPIS_BLOCK", "青金石块"),
            Map.entry("LAPIS_LAZULI", "青金石"),
            Map.entry("LEATHER", "皮革"),
            Map.entry("LIGHT_BLUE_DYE", "淡蓝色染料"),
            Map.entry("LIGHT_GRAY_DYE", "淡灰色染料"),
            Map.entry("LIME_DYE", "黄绿色染料"),
            Map.entry("MAGENTA_DYE", "品红色染料"),
            Map.entry("NETHERITE_INGOT", "下界合金锭"),
            Map.entry("NETHER_STAR", "下界之星"),
            Map.entry("OAK_LOG", "橡木原木"),
            Map.entry("OBSIDIAN", "黑曜石"),
            Map.entry("ORANGE_DYE", "橙色染料"),
            Map.entry("PINK_DYE", "粉红色染料"),
            Map.entry("POPPY", "虞美人"),
            Map.entry("POTION", "药水"),
            Map.entry("PRISMARINE_CRYSTALS", "海晶砂粒"),
            Map.entry("PRISMARINE_SHARD", "海晶碎片"),
            Map.entry("PURPLE_DYE", "紫色染料"),
            Map.entry("QUARTZ", "下界石英"),
            Map.entry("RAW_IRON", "粗铁"),
            Map.entry("REDSTONE", "红石粉"),
            Map.entry("REDSTONE_BLOCK", "红石块"),
            Map.entry("REDSTONE_LAMP", "红石灯"),
            Map.entry("RED_DYE", "红色染料"),
            Map.entry("ROTTEN_FLESH", "腐肉"),
            Map.entry("SEA_LANTERN", "海晶灯"),
            Map.entry("SHULKER_SHELL", "潜影壳"),
            Map.entry("SPIDER_EYE", "蜘蛛眼"),
            Map.entry("STICK", "木棍"),
            Map.entry("STRING", "线"),
            Map.entry("TOTEM_OF_UNDYING", "不死图腾"),
            Map.entry("WHITE_DYE", "白色染料"),
            Map.entry("YELLOW_DYE", "黄色染料"));

    /** The names of the guns and attachments, out of their packs. */
    private static final Properties PROXIES = loadProxies();

    private IngredientNames() {}

    /** @param type "GUN" or "ATTACHMENT" */
    public static String proxy(String type, String id) {
        String kind = "GUN".equalsIgnoreCase(type) ? "guns." : "attachments.";
        String name = PROXIES.getProperty(kind + id, "").replaceAll("§.", "").trim();
        return name.isEmpty() ? id : name;
    }

    /** @return a name for materials of which any will do, or null where it is one certain material */
    public static String group(Set<String> materials) {
        if (materials.size() < 2) return null;
        if (all(materials, "_PLANKS")) return "任意木板";
        if (all(materials, "_WOOL")) return "任意羊毛";
        if (all(materials, "_LOG", "_WOOD", "_STEM", "_HYPHAE")) return "任意原木";
        if (all(materials, "_DYE")) return "任意染料";
        return one(materials.stream().sorted().findFirst().orElseThrow()) + "等";
    }

    public static String of(Set<String> materials) {
        String group = group(materials);
        return group != null ? group : one(materials.iterator().next());
    }

    /** Better the name in the code than none: it can still be looked up. */
    private static String one(String material) {
        return NAMES.getOrDefault(material, material.toLowerCase(Locale.ROOT));
    }

    private static Properties loadProxies() {
        Properties names = new Properties();
        try (var stream = IngredientNames.class.getResourceAsStream("/proxy_item_names.properties")) {
            if (stream != null) names.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (IOException unreadable) {
            names.clear();
        }
        return names;
    }

    static boolean knows(String material) {
        return NAMES.containsKey(material);
    }

    private static boolean all(Set<String> materials, String... endings) {
        return materials.stream().allMatch(material -> {
            for (String ending : endings) if (material.endsWith(ending)) return true;
            return false;
        });
    }
}
