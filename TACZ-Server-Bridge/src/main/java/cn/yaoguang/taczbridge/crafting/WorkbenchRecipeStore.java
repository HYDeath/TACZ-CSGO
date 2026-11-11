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
import java.util.regex.Pattern;

/** Loads the immutable server-authoritative subset of TACZ workbench recipes. */
public final class WorkbenchRecipeStore {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    private final TaczBridgePlugin plugin;
    private Map<String, Recipe> recipes = Map.of();

    public WorkbenchRecipeStore(TaczBridgePlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public Recipe find(String recipeId) {
        String normalized = GunIdResolver.normalize(recipeId);
        Recipe exact = recipes.get(normalized);
        if (exact != null) return exact;
        String canonical = GunIdResolver.stripBuildSuffix(normalized);
        Recipe recipe = recipes.get(canonical);
        if (recipe != null) return recipe;
        if (canonical.startsWith("cs2_wt:melee/")) {
            String suffix = canonical.substring("cs2_wt:melee/".length());
            for (Map.Entry<String, Recipe> entry : recipes.entrySet()) {
                String candidate = GunIdResolver.stripBuildSuffix(entry.getKey());
                if (candidate.startsWith("cs2_wt:gun/") && candidate.endsWith("/" + suffix)) {
                    return entry.getValue();
                }
            }
        }
        int colon = canonical.indexOf(':');
        if (colon > 0) {
            String pathOnly = canonical.substring(colon + 1);
            for (Map.Entry<String, Recipe> entry : recipes.entrySet()) {
                String candidate = GunIdResolver.stripBuildSuffix(entry.getKey());
                int candidateColon = candidate.indexOf(':');
                if (candidateColon > 0 && candidate.substring(candidateColon + 1).equals(pathOnly)) {
                    return entry.getValue();
                }
            }
        }
        return null;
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

            Map<String, Recipe> next = new HashMap<>();
            for (String recipeId : root.getKeys(false)) {
                requireIdentifier(recipeId, "recipe id");
                ConfigurationSection section = root.getConfigurationSection(recipeId);
                if (section == null) continue;

                Set<String> workbenches = new HashSet<>(section.getStringList("workbenches"));
                if (workbenches.isEmpty()) workbenches.add("tacz:gun_smith_table");
                for (String workbench : workbenches) requireIdentifier(workbench, "workbench id");

                List<Ingredient> ingredients = new ArrayList<>();
                for (Map<?, ?> raw : section.getMapList("ingredients")) {
                    int count = raw.get("count") instanceof Number number ? number.intValue() : 0;
                    String proxyType = String.valueOf(raw.containsKey("proxy-type") ? raw.get("proxy-type") : "");
                    String proxyId = String.valueOf(raw.containsKey("proxy-id") ? raw.get("proxy-id") : "");
                    if (count <= 0) throw new IllegalArgumentException("invalid ingredient in " + recipeId);
                    if (!proxyType.isBlank() && !proxyId.isBlank()) {
                        ingredients.add(Ingredient.proxy(proxyType, proxyId, count));
                        continue;
                    }
                    Object materialsValue = raw.get("materials");
                    if (!(materialsValue instanceof List<?> materialNames)) {
                        throw new IllegalArgumentException("invalid ingredient in " + recipeId);
                    }
                    Set<Material> materials = new HashSet<>();
                    for (Object materialName : materialNames) {
                        try {
                            Material material = Material.valueOf(materialName.toString().toUpperCase(Locale.ROOT));
                            if (material.isItem() && !material.isAir()) materials.add(material);
                        } catch (IllegalArgumentException ignored) {
                            throw new IllegalArgumentException("unknown material " + materialName + " in " + recipeId);
                        }
                    }
                    if (materials.isEmpty()) throw new IllegalArgumentException("empty ingredient in " + recipeId);
                    ingredients.add(Ingredient.materials(Set.copyOf(materials), count));
                }
                if (ingredients.isEmpty()) throw new IllegalArgumentException("recipe has no ingredients: " + recipeId);
                ingredients = mergeIngredients(ingredients);

                ConfigurationSection output = section.getConfigurationSection("result");
                if (output == null) throw new IllegalArgumentException("missing result in " + recipeId);
                String typeName = output.getString("type", "");
                ResultType type = parseResultType(typeName);
                String resultId = output.getString("id", "");
                requireIdentifier(resultId, "result id");
                int count = output.getInt("count", 1);
                validateThrowableResult(type, resultId, count);
                if (count < 1 || count > 64 || ((type == ResultType.GUN || type == ResultType.MELEE) && count != 1)) {
                    throw new IllegalArgumentException("invalid result count in " + recipeId);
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
                next.put(recipeId, new Recipe(recipeId, Set.copyOf(workbenches),
                        List.copyOf(ingredients), result));
            }
            recipes = Map.copyOf(next);
            plugin.getLogger().info("[TaczBridge] Loaded " + recipes.size()
                    + " authoritative workbench recipe(s).");
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[TaczBridge] Failed to load workbench recipes; keeping previous snapshot: "
                    + e.getMessage());
            return false;
        }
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
