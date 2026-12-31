package cn.yaoguang.taczbridge.cs2data;

import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Which CS2 surface a Minecraft block counts as, and what a bullet loses in it. */
public final class Cs2Materials {
    /**
     * @param penetration  how easily a bullet gets through; higher is softer
     * @param sameMaterial replaces {@code penetration} when it goes in and out through this material, 0 = not set
     * @param damageLost   share of the damage lost on the way in
     */
    public record Material(String name, double penetration, double sameMaterial, double damageLost) {
        /** Windows, panes and bars: thin in CS2 however thick the block is. */
        public boolean pane() { return damageLost < SOLID_DAMAGE_LOST; }
    }

    public static final double SOLID_DAMAGE_LOST = 0.16;
    static final Material CONCRETE = new Material("concrete", 0.4, 0.0, SOLID_DAMAGE_LOST);
    public static final Material FLESH = new Material("flesh", 0.9, 0.0, SOLID_DAMAGE_LOST);

    private static final List<String> WOODS = List.of("spruce", "birch", "jungle", "acacia", "dark_oak",
            "pale_oak", "mangrove", "cherry", "bamboo", "crimson", "warped");
    private static final List<String> COLOURS = List.of("light_blue", "light_gray", "orange", "magenta",
            "yellow", "lime", "pink", "gray", "cyan", "purple", "blue", "brown", "green", "red", "black");
    private static final List<String> WOODEN_THINGS = List.of("chest", "barrel", "bookshelf", "crafting_table",
            "lectern", "loom", "composter", "cartography_table", "fletching_table", "smithing_table",
            "note_block", "jukebox", "beehive", "bee_nest", "ladder", "_planks", "_log", "_wood", "_stem",
            "_hyphae", "_sign", "_shelf");
    private static final List<String> SHAPES = List.of("_stairs", "_slab", "_wall", "_fence_gate", "_fence",
            "_pressure_plate", "_button", "_pillar");

    private final Map<String, Material> materials = new HashMap<>();
    private final Map<String, String> blocks = new HashMap<>();
    private final Map<String, Material> resolved = new java.util.concurrent.ConcurrentHashMap<>();

    /** @param root {@code global/materials.json}, or null for concrete everywhere */
    public Cs2Materials(JsonObject root) {
        if (root == null) return;
        JsonObject kinds = root.getAsJsonObject("cs_materials");
        if (kinds != null) {
            for (String name : kinds.keySet()) {
                JsonObject kind = kinds.getAsJsonObject(name);
                materials.put(name, new Material(name, number(kind, "penetration_modifier", CONCRETE.penetration),
                        number(kind, "same_material_bonus", 0.0),
                        number(kind, "damage_lost_modifier", SOLID_DAMAGE_LOST)));
            }
        }
        JsonObject map = root.getAsJsonObject("minecraft_blocks");
        if (map != null) map.keySet().forEach(block -> blocks.put(block, map.get(block).getAsString()));
    }

    /** @param blockName the block's name, such as {@code oak_planks}; any case */
    public Material of(String blockName) {
        if (blockName == null) return CONCRETE;
        return resolved.computeIfAbsent(blockName.toLowerCase(Locale.ROOT), this::find);
    }

    private Material find(String block) {
        Material exact = listed(block);
        if (exact != null) return exact;
        String plain = replacePrefix(replacePrefix(block, WOODS, "oak"), COLOURS, "white");
        if (plain.startsWith("stripped_")) plain = replacePrefix(plain.substring("stripped_".length()), WOODS, "oak");
        exact = listed(plain);
        if (exact != null) return exact;
        for (String shape : SHAPES) {
            if (!plain.endsWith(shape)) continue;
            String base = plain.substring(0, plain.length() - shape.length());
            for (String candidate : List.of(base, base + "s", base + "_planks", base + "_block")) {
                exact = listed(candidate);
                if (exact != null) return exact;
            }
        }
        if (WOODEN_THINGS.stream().anyMatch(plain::contains)) return named("wood");
        if (plain.contains("glass")) return named("glass");
        if (plain.endsWith("_wool") || plain.endsWith("_carpet") || plain.endsWith("_bed")) return named("cardboard");
        if (plain.contains("brick")) return named("brick");
        if (plain.contains("iron") || plain.contains("copper") || plain.contains("gold_block")
                || plain.contains("cauldron") || plain.contains("chain")) return named("metal");
        if (plain.contains("sand") || plain.contains("dirt") || plain.contains("mud")
                || plain.contains("gravel") || plain.contains("snow")) return named("dirt");
        return named("concrete");
    }

    private Material listed(String block) {
        String name = blocks.get(block);
        return name == null ? null : named(name);
    }

    private Material named(String name) {
        return materials.getOrDefault(name, CONCRETE);
    }

    private static String replacePrefix(String block, List<String> prefixes, String replacement) {
        for (String prefix : prefixes) {
            if (block.startsWith(prefix + "_")) return replacement + block.substring(prefix.length());
        }
        return block;
    }

    private static double number(JsonObject object, String key, double fallback) {
        return object.has(key) ? object.get(key).getAsDouble() : fallback;
    }
}
