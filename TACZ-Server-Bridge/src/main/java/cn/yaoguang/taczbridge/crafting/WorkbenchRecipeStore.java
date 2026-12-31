package cn.yaoguang.taczbridge.crafting;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.item.GunIdResolver;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Loads the immutable server-authoritative subset of TACZ workbench recipes. */
public final class WorkbenchRecipeStore {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    private final TaczBridgePlugin plugin;
    /** Read from the threads of all regions. */
    private volatile Map<String, Recipe> recipes = Map.of();

    public WorkbenchRecipeStore(TaczBridgePlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public Recipe find(String recipeId) {
        return find(recipes, recipeId);
    }

    /** The id as it is, or without the hash of a build: that covers every recipe of the packs we ship. */
    static Recipe find(Map<String, Recipe> recipes, String recipeId) {
        String normalized = GunIdResolver.normalize(recipeId);
        Recipe exact = recipes.get(normalized);
        return exact != null ? exact : recipes.get(GunIdResolver.stripBuildSuffix(normalized));
    }

    /** Whether a gun has this part from the table, such as the silencer of an M4A1-S. */
    public boolean isMadeWith(String gunId, String slot, String attachmentId) {
        String gun = GunIdResolver.normalize(gunId);
        for (Recipe recipe : recipes.values()) {
            Result result = recipe.result();
            if (result.type() == ResultType.GUN && gun.equals(GunIdResolver.normalize(result.id()))
                    && GunIdResolver.normalize(attachmentId).equals(result.attachments().get(slot))) return true;
        }
        return false;
    }

    public int size() {
        return recipes.size();
    }

    public boolean reload() {
        try (InputStream input = plugin.getResource("workbench_recipes.yml")) {
            if (input == null) {
                recipes = Map.of();
                plugin.getLogger().warning("[TaczBridge] No bundled workbench_recipes.yml; "
                        + "authoritative workbench crafting is disabled.");
                return true;
            }
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(input, StandardCharsets.UTF_8));
            ConfigurationSection root = yaml.getConfigurationSection("recipes");
            if (root == null) throw new IllegalArgumentException("missing recipes section");

            recipes = parse(root, material -> material.isItem() && !material.isAir(),
                    problem -> plugin.getLogger().warning("[TaczBridge] Workbench recipes: " + problem));
            plugin.getLogger().info("[TaczBridge] Loaded " + recipes.size()
                    + " authoritative workbench recipe(s).");
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[TaczBridge] Failed to load workbench recipes; keeping previous snapshot: "
                    + e.getMessage());
            return false;
        }
    }

    /**
     * One bad recipe is left out, the others stay.
     *
     * @param usable whether a material is an item; only a running server can tell
     */
    static Map<String, Recipe> parse(ConfigurationSection root, Predicate<Material> usable, Consumer<String> problems) {
        Map<String, Recipe> next = new HashMap<>();
        Set<String> unknown = new TreeSet<>();
        for (String recipeId : root.getKeys(false)) {
            try {
                next.put(recipeId, parseRecipe(recipeId, root.getConfigurationSection(recipeId), usable, unknown));
            } catch (RuntimeException error) {
                problems.accept("skipped " + recipeId + ": " + error.getMessage());
            }
        }
        // An older server does not have every wood; the others still count.
        if (!unknown.isEmpty()) problems.accept("materials this server does not know: " + String.join(", ", unknown));
        return Map.copyOf(next);
    }

    private static Recipe parseRecipe(String recipeId, ConfigurationSection section, Predicate<Material> usable,
                                      Set<String> unknown) {
        requireIdentifier(recipeId, "recipe id");
        if (section == null) throw new IllegalArgumentException("not a section");

        Set<String> workbenches = new HashSet<>(section.getStringList("workbenches"));
        if (workbenches.isEmpty()) workbenches.add("tacz:gun_smith_table");
        for (String workbench : workbenches) requireIdentifier(workbench, "workbench id");

        List<Ingredient> ingredients = new ArrayList<>();
        for (Map<?, ?> raw : section.getMapList("ingredients")) {
            int count = raw.get("count") instanceof Number number ? number.intValue() : 0;
            String proxyType = String.valueOf(raw.containsKey("proxy-type") ? raw.get("proxy-type") : "");
            String proxyId = String.valueOf(raw.containsKey("proxy-id") ? raw.get("proxy-id") : "");
            if (count <= 0) throw new IllegalArgumentException("invalid ingredient");
            if (!proxyType.isBlank() && !proxyId.isBlank()) {
                ingredients.add(Ingredient.proxy(proxyType, proxyId, count));
                continue;
            }
            if (!(raw.get("materials") instanceof List<?> materialNames)) {
                throw new IllegalArgumentException("invalid ingredient");
            }
            Set<Material> materials = new HashSet<>();
            for (Object materialName : materialNames) {
                Material material = Material.getMaterial(materialName.toString().toUpperCase(Locale.ROOT));
                if (material != null && usable.test(material)) materials.add(material);
                else unknown.add(materialName.toString());
            }
            if (materials.isEmpty()) throw new IllegalArgumentException("ingredient without a known material");
            ingredients.add(Ingredient.materials(Set.copyOf(materials), count));
        }
        if (ingredients.isEmpty()) throw new IllegalArgumentException("no ingredients");
        ingredients = mergeIngredients(ingredients);

        ConfigurationSection output = section.getConfigurationSection("result");
        if (output == null) throw new IllegalArgumentException("missing result");
        ResultType type = parseResultType(output.getString("type", ""));
        String resultId = output.getString("id", "");
        requireIdentifier(resultId, "result id");
        int count = output.getInt("count", 1);
        validateThrowableResult(type, resultId, count);
        if (count < 1 || count > 64 || ((type == ResultType.GUN || type == ResultType.MELEE) && count != 1)) {
            throw new IllegalArgumentException("invalid result count");
        }
        Map<String, String> attachments = new HashMap<>();
        ConfigurationSection attachmentSection = output.getConfigurationSection("attachments");
        if (attachmentSection != null) {
            for (String slot : attachmentSection.getKeys(false)) {
                String attachmentId = attachmentSection.getString(slot, "");
                requireIdentifier(attachmentId, "attachment id");
                attachments.put(slot.toUpperCase(Locale.ROOT), attachmentId);
            }
        }
        Result result = new Result(type, resultId, count,
                output.getString("fire-mode", "SEMI").toUpperCase(Locale.ROOT),
                output.getString("display-id"), Map.copyOf(attachments));
        return new Recipe(recipeId, Set.copyOf(workbenches), List.copyOf(ingredients), result);
    }

    static ResultType parseResultType(String value) {
        try {
            return ResultType.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("unsupported workbench result type: " + value, error);
        }
    }

    static void validateThrowableResult(ResultType type, String resultId, int count) {
        if (type == ResultType.THROWABLE
                && (!"lrtactical:c4".equals(resultId) || count != 1)) {
            throw new IllegalArgumentException("only canonical lrtactical:c4 x1 throwable is allowed");
        }
    }

    private static void requireIdentifier(String value, String label) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid " + label + ": " + value);
        }
    }

    private static List<Ingredient> mergeIngredients(List<Ingredient> ingredients) {
        Map<IngredientKey, Integer> totals = new java.util.LinkedHashMap<>();
        Map<IngredientKey, Ingredient> first = new java.util.LinkedHashMap<>();
        for (Ingredient ingredient : ingredients) {
            IngredientKey key = new IngredientKey(ingredient.materials(),
                    ingredient.proxyType().toUpperCase(Locale.ROOT),
                    GunIdResolver.normalize(ingredient.proxyId()));
            int total = Math.addExact(totals.getOrDefault(key, 0), ingredient.count());
            if (total > 2304) throw new IllegalArgumentException("ingredient count exceeds 2304");
            totals.put(key, total);
            first.putIfAbsent(key, ingredient);
        }
        List<Ingredient> merged = new ArrayList<>(totals.size());
        for (Map.Entry<IngredientKey, Integer> entry : totals.entrySet()) {
            Ingredient source = first.get(entry.getKey());
            merged.add(source.isProxy()
                    ? Ingredient.proxy(source.proxyType(), source.proxyId(), entry.getValue())
                    : Ingredient.materials(source.materials(), entry.getValue()));
        }
        return merged;
    }

    private record IngredientKey(Set<Material> materials, String proxyType, String proxyId) {}

    public record Recipe(String id, Set<String> workbenchIds,
                         List<Ingredient> ingredients, Result result) {}

    public record Ingredient(Set<Material> materials, int count, String proxyType, String proxyId) {
        public static Ingredient materials(Set<Material> materials, int count) {
            return new Ingredient(materials, count, "", "");
        }
        public static Ingredient proxy(String type, String id, int count) {
            return new Ingredient(Set.of(), count, type, id);
        }
        public boolean isProxy() { return !proxyType.isBlank() && !proxyId.isBlank(); }
    }

    public record Result(ResultType type, String id, int count,
                         String fireMode, String displayId,
                         Map<String, String> attachments) {}

    public enum ResultType { GUN, ATTACHMENT, AMMO, MELEE, THROWABLE }
}
