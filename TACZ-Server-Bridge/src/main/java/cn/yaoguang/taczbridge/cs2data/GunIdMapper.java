package cn.yaoguang.taczbridge.cs2data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Maps TACZ gun IDs onto v3 weapon ids. Unmapped IDs (vvip/CF/etc.) stay on YAML. */
public final class GunIdMapper {
    private final Set<String> allowedNamespaces;
    private final Set<String> excludedNamespaces;
    private final Map<String, String> exact;
    private final Set<String> matchOnly;
    private final Map<String, String> exactPaths;
    private final List<PrefixRule> prefixes;
    private final List<NeedleRule> needles;

    public GunIdMapper(JsonObject root) {
        this.allowedNamespaces = strings(root.get("allowed_namespaces"));
        this.excludedNamespaces = strings(root.get("excluded_namespaces"));
        this.exact = stringMap(object(root, "exact"));
        this.matchOnly = strings(root.get("match_only"));
        this.exactPaths = stringMap(object(root, "exact_paths"));
        this.prefixes = prefixRules(root.getAsJsonArray("path_prefixes"));
        this.needles = needleRules(root.getAsJsonArray("needles"));
    }

    /** Guns of other packs that stand for a CS2 gun in a match and are what their pack makes them everywhere else. */
    public boolean matchOnly(@Nullable String gunId) {
        return gunId != null && matchOnly.contains(gunId.trim().toLowerCase(Locale.ROOT));
    }

    public @Nullable String weaponId(@Nullable String gunId) {
        if (gunId == null || gunId.isBlank()) return null;
        String normalized = gunId.trim().toLowerCase(Locale.ROOT);
        String mapped = exact.get(normalized);
        if (mapped != null) return mapped;

        int colon = normalized.indexOf(':');
        String namespace = colon < 0 ? "" : normalized.substring(0, colon);
        String path = colon < 0 ? normalized : normalized.substring(colon + 1);
        if (excludedNamespaces.contains(namespace)) return null;
        if (namespace.equals("cs2knife") || namespace.equals("lrtactical")) return null;
        boolean allowed = allowedNamespaces.isEmpty() || allowedNamespaces.contains(namespace);

        mapped = exactPaths.get(path);
        if (mapped != null && allowed) return mapped;

        for (PrefixRule rule : prefixes) {
            if (rule.namespace.equals(namespace) && path.startsWith(rule.prefix)) return rule.weapon;
        }
        if (!allowed) return null;
        for (NeedleRule rule : needles) {
            for (String needle : rule.any) {
                if (path.contains(needle) || normalized.contains(needle)) return rule.weapon;
            }
        }
        return null;
    }

    private static JsonObject object(JsonObject parent, String key) {
        return parent.has(key) && parent.get(key).isJsonObject() ? parent.getAsJsonObject(key) : new JsonObject();
    }

    private static Set<String> strings(JsonElement element) {
        Set<String> values = new HashSet<>();
        if (element == null || !element.isJsonArray()) return values;
        for (JsonElement item : element.getAsJsonArray()) {
            values.add(item.getAsString().toLowerCase(Locale.ROOT));
        }
        return values;
    }

    private static Map<String, String> stringMap(JsonObject object) {
        Map<String, String> map = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            map.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue().getAsString());
        }
        return map;
    }

    private static List<PrefixRule> prefixRules(JsonArray array) {
        List<PrefixRule> rules = new ArrayList<>();
        if (array == null) return rules;
        for (JsonElement element : array) {
            JsonObject object = element.getAsJsonObject();
            rules.add(new PrefixRule(
                    object.get("namespace").getAsString().toLowerCase(Locale.ROOT),
                    object.get("prefix").getAsString().toLowerCase(Locale.ROOT),
                    object.get("weapon").getAsString()));
        }
        return rules;
    }

    private static List<NeedleRule> needleRules(JsonArray array) {
        List<NeedleRule> rules = new ArrayList<>();
        if (array == null) return rules;
        for (JsonElement element : array) {
            JsonObject object = element.getAsJsonObject();
            List<String> any = new ArrayList<>();
            for (JsonElement needle : object.getAsJsonArray("any")) {
                any.add(needle.getAsString().toLowerCase(Locale.ROOT));
            }
            rules.add(new NeedleRule(List.copyOf(any), object.get("weapon").getAsString()));
        }
        return rules;
    }

    private record PrefixRule(String namespace, String prefix, String weapon) {}
    private record NeedleRule(List<String> any, String weapon) {}
}
