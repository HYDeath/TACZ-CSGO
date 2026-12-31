package com.tacz.guns.crafting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What a tag stands for while the game has not bound it: a server with plugins never sends the tags of this mod.
 * Same meaning as BUILTIN_TAGS in TACZ-Server-Bridge/extract_workbench_recipes.mjs. A bound tag always wins.
 */
public final class GunSmithTags {
    private static final Map<String, List<String>> TAGS = new HashMap<>();

    static {
        put("forge:dusts/glowstone", "glowstone_dust");
        put("forge:dusts/redstone", "redstone");
        put("forge:gems/amethyst", "amethyst_shard");
        put("forge:gems/diamond", "diamond");
        put("forge:gems/emerald", "emerald");
        put("forge:gems/lapis", "lapis_lazuli");
        put("forge:gems/quartz", "quartz");
        put("forge:glass", "glass");
        put("forge:glass/colorless", "glass");
        put("forge:glass_panes", "glass_pane");
        put("forge:glass_panes/colorless", "glass_pane");
        put("forge:gunpowder", "gunpowder");
        put("forge:ingots/copper", "copper_ingot");
        put("forge:ingots/gold", "gold_ingot");
        put("forge:ingots/iron", "iron_ingot");
        put("forge:ingots/netherite", "netherite_ingot");
        put("forge:nuggets/gold", "gold_nugget");
        put("forge:nuggets/iron", "iron_nugget");
        put("forge:rods/wooden", "stick");
        put("forge:storage_blocks/copper", "copper_block");
        put("forge:storage_blocks/diamond", "diamond_block");
        put("forge:storage_blocks/emerald", "emerald_block");
        put("forge:storage_blocks/gold", "gold_block");
        put("forge:storage_blocks/iron", "iron_block");
        put("forge:storage_blocks/lapis", "lapis_block");
        put("forge:storage_blocks/quartz", "quartz_block");
        put("forge:storage_blocks/redstone", "redstone_block");
        put("tacz:dusts/glowstone", "glowstone_dust");
        put("tacz:dusts/redstone", "redstone");
        put("tacz:gems/amethyst", "amethyst_shard");
        put("tacz:gems/diamond", "diamond");
        put("tacz:gems/emerald", "emerald");
        put("tacz:gems/lapis", "lapis_lazuli");
        put("tacz:gems/quartz", "quartz");
        put("tacz:glass", "glass");
        put("tacz:glass/colorless", "glass");
        put("tacz:glass_panes", "glass_pane");
        put("tacz:glass_panes/colorless", "glass_pane");
        put("tacz:gunpowder", "gunpowder");
        put("tacz:ingots/copper", "copper_ingot");
        put("tacz:ingots/gold", "gold_ingot");
        put("tacz:ingots/iron", "iron_ingot");
        put("tacz:ingots/netherite", "netherite_ingot");
        put("tacz:nuggets/gold", "gold_nugget");
        put("tacz:nuggets/iron", "iron_nugget");
        put("tacz:rods/wooden", "stick");
        put("tacz:storage_blocks/copper", "copper_block");
        put("tacz:storage_blocks/diamond", "diamond_block");
        put("tacz:storage_blocks/emerald", "emerald_block");
        put("tacz:storage_blocks/gold", "gold_block");
        put("tacz:storage_blocks/iron", "iron_block");
        put("tacz:storage_blocks/lapis", "lapis_block");
        put("tacz:storage_blocks/quartz", "quartz_block");
        put("tacz:storage_blocks/redstone", "redstone_block");
        put("tacz:dyes/black", "black_dye");
        put("tacz:dyes/blue", "blue_dye");
        put("tacz:dyes/brown", "brown_dye");
        put("tacz:dyes/cyan", "cyan_dye");
        put("tacz:dyes/gray", "gray_dye");
        put("tacz:dyes/green", "green_dye");
        put("tacz:dyes/light_blue", "light_blue_dye");
        put("tacz:dyes/light_gray", "light_gray_dye");
        put("tacz:dyes/lime", "lime_dye");
        put("tacz:dyes/magenta", "magenta_dye");
        put("tacz:dyes/orange", "orange_dye");
        put("tacz:dyes/pink", "pink_dye");
        put("tacz:dyes/purple", "purple_dye");
        put("tacz:dyes/red", "red_dye");
        put("tacz:dyes/white", "white_dye");
        put("tacz:dyes/yellow", "yellow_dye");
        put("tacz:feathers", "feather");
        put("tacz:leather", "leather");
        put("tacz:nether_stars", "nether_star");
        put("tacz:raw_materials/iron", "raw_iron");
        put("tacz:raw_materials", "raw_iron");
        put("tacz:rods/blaze", "blaze_rod");
        put("tacz:ores/netherite_scrap", "ancient_debris");
        put("tacz:ores/netherite", "ancient_debris");
        put("tacz:storage_blocks/amethyst", "amethyst_block");
        put("tacz:storage_blocks/coal", "coal_block");
        put("tacz:quartz", "quartz");
        put("c:ingots/copper", "copper_ingot");
        put("c:ingots/iron", "iron_ingot");
        put("c:iron_ingots", "iron_ingot");
        put("c:gunpowders", "gunpowder");

        // The vanilla lists are complete. An id that a version of the game does not know is skipped.
        List<String> burning = new ArrayList<>();
        for (String wood : new String[]{"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "pale_oak", "mangrove", "cherry", "poplar"}) {
            burning.add("minecraft:" + wood + "_log");
            burning.add("minecraft:" + wood + "_wood");
            burning.add("minecraft:stripped_" + wood + "_log");
            burning.add("minecraft:stripped_" + wood + "_wood");
        }
        List<String> logs = new ArrayList<>(burning);
        for (String wood : new String[]{"crimson", "warped"}) {
            logs.add("minecraft:" + wood + "_stem");
            logs.add("minecraft:stripped_" + wood + "_stem");
            logs.add("minecraft:" + wood + "_hyphae");
            logs.add("minecraft:stripped_" + wood + "_hyphae");
        }
        List<String> planks = new ArrayList<>();
        for (String wood : new String[]{"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "pale_oak", "mangrove", "cherry", "poplar", "bamboo", "crimson", "warped"}) {
            planks.add("minecraft:" + wood + "_planks");
        }
        List<String> wool = new ArrayList<>();
        for (String color : new String[]{"white", "black", "blue", "brown", "cyan", "gray", "green", "light_blue", "light_gray", "lime", "magenta", "orange", "pink", "purple", "red", "yellow"}) {
            wool.add("minecraft:" + color + "_wool");
        }
        TAGS.put("minecraft:logs", List.copyOf(logs));
        TAGS.put("minecraft:logs_that_burn", List.copyOf(burning));
        TAGS.put("minecraft:planks", List.copyOf(planks));
        TAGS.put("minecraft:wool", List.copyOf(wool));
        TAGS.put("tacz:wool", List.copyOf(wool));
        TAGS.put("tacz:planks", List.copyOf(planks));
    }

    private GunSmithTags() {
    }

    private static void put(String tag, String item) {
        TAGS.put(tag, List.of("minecraft:" + item));
    }

    /**
     * @return item ids for the tag, empty when nothing is known about it. Ids that only follow from the name of
     * the tag may not exist; the caller drops those.
     */
    public static List<String> items(String tag) {
        List<String> known = TAGS.get(tag);
        if (known != null) return known;
        String path = tag.substring(tag.indexOf(':') + 1);
        int slash = path.indexOf('/');
        if (slash < 0) return List.of();
        String name = path.substring(slash + 1);
        String item = switch (path.substring(0, slash)) {
            case "ingots" -> name + "_ingot";
            case "nuggets" -> name + "_nugget";
            case "storage_blocks" -> name + "_block";
            case "gems" -> name.equals("lapis") ? "lapis_lazuli" : name;
            case "dyes" -> name + "_dye";
            case "dusts" -> name;
            case "rods" -> name + "_rod";
            default -> null;
        };
        return item == null ? List.of() : List.of("minecraft:" + item);
    }
}
