package cn.yaoguang.csgoarena.storage;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Replaces an old configuration file with the one this version ships and puts back what the server's owner had
 * changed: a value counts as changed when it is not the one the old version shipped.
 */
public final class ConfigUpgrade {
    private ConfigUpgrade() {
    }

    /**
     * @param shipped the resource with the file as the old version shipped it, or null when it is not known: then
     *                nothing can be put back and only the copy {@code <name>.bak} keeps the owner's values
     * @return the values that were kept
     * @throws IOException when the old file could not be copied; it is still in place then
     */
    public static List<String> replace(Plugin plugin, String name, String shipped, String versionKey) throws IOException {
        File file = new File(plugin.getDataFolder(), name);
        YamlConfiguration mine = YamlConfiguration.loadConfiguration(file);
        Files.copy(file.toPath(), new File(plugin.getDataFolder(), name + ".bak").toPath(), StandardCopyOption.REPLACE_EXISTING);
        YamlConfiguration old = shipped == null ? null : resource(plugin, shipped);
        YamlConfiguration fresh = resource(plugin, name);
        List<String> kept = old == null || fresh == null ? List.of() : carryOver(mine, old, fresh, versionKey);
        plugin.saveResource(name, true);
        if (!kept.isEmpty()) fresh.save(file);
        return kept;
    }

    private static YamlConfiguration resource(Plugin plugin, String name) throws IOException {
        try (InputStream in = plugin.getResource(name)) {
            return in == null ? null : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    /** Puts into {@code fresh} what {@code mine} has changed against {@code old}. */
    static List<String> carryOver(FileConfiguration mine, FileConfiguration old, FileConfiguration fresh, String versionKey) {
        List<String> kept = new ArrayList<>();
        for (String key : mine.getKeys(true)) {
            if (key.equals(versionKey) || mine.isConfigurationSection(key)) continue;
            Object own = mine.get(key);
            Object before = old.get(key);
            if (same(own, before)) continue;
            if (own instanceof List<?> list) {
                if (entries(list) || before instanceof List<?> was && entries(was)) {
                    fresh.set(key, mergeEntries(key, list, listOf(before), listOf(fresh.get(key)), kept));
                    continue;
                }
                own = withNewWords(list, listOf(before), listOf(fresh.get(key)));
            }
            fresh.set(key, own);
            kept.add(key);
        }
        return kept;
    }

    /** The owner's own list of words, and the ones that are new in this version. */
    private static List<Object> withNewWords(List<?> own, List<?> before, List<?> now) {
        Set<Object> words = new LinkedHashSet<>(own);
        for (Object word : now) if (word instanceof String && !before.contains(word)) words.add(word);
        return words.size() == own.size() ? new ArrayList<>(own) : new ArrayList<>(words);
    }

    /** Lists of things with a {@code gunId}: every thing is compared by itself, field by field. */
    private static List<Object> mergeEntries(String key, List<?> own, List<?> before, List<?> now, List<String> kept) {
        Map<String, Map<?, ?>> mine = byId(own);
        Map<String, Map<?, ?>> old = byId(before);
        Map<String, Map<?, ?>> fresh = byId(now);
        List<Object> result = new ArrayList<>();
        fresh.forEach((id, entry) -> {
            Map<?, ?> was = old.get(id);
            Map<?, ?> is = mine.get(id);
            if (is == null) {
                if (was == null) result.add(entry);
                else kept.add(key + " without " + id);
                return;
            }
            Map<Object, Object> merged = new LinkedHashMap<>(entry);
            Set<Object> fields = new LinkedHashSet<>(is.keySet());
            if (was != null) fields.addAll(was.keySet());
            for (Object field : fields) {
                if (same(is.get(field), was == null ? entry.get(field) : was.get(field))) continue;
                if (is.get(field) == null) merged.remove(field);
                else merged.put(field, is.get(field));
                kept.add(id + "." + field);
            }
            result.add(merged);
        });
        mine.forEach((id, entry) -> {
            if (fresh.containsKey(id) || old.containsKey(id) && same(entry, old.get(id))) return;
            result.add(entry);
            kept.add(key + " with " + id);
        });
        return result;
    }

    private static boolean entries(List<?> list) {
        return !list.isEmpty() && list.stream().allMatch(entry -> entry instanceof Map<?, ?> map && map.get("gunId") != null);
    }

    private static Map<String, Map<?, ?>> byId(List<?> list) {
        Map<String, Map<?, ?>> byId = new LinkedHashMap<>();
        for (Object entry : list) {
            if (entry instanceof Map<?, ?> map && map.get("gunId") != null) byId.putIfAbsent(String.valueOf(map.get("gunId")), map);
        }
        return byId;
    }

    private static List<?> listOf(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) return x.doubleValue() == y.doubleValue();
        return Objects.equals(a, b);
    }
}
