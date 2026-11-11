package cn.yaoguang.taczbridge.crafting;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Trusted logical workbench ID to physical footprint mapping. */
public final class WorkbenchProfileStore {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private static final Set<String> PHYSICAL_TYPES = Set.of(
            "tacz:gun_smith_table", "tacz:workbench_a", "tacz:workbench_b", "tacz:workbench_c");

    private final TaczBridgePlugin plugin;
    private Map<String, Profile> profiles = Map.of();

    public WorkbenchProfileStore(TaczBridgePlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public @Nullable Profile find(String logicalId) {
        if (logicalId == null) return null;
        Profile exact = profiles.get(normalize(logicalId));
        if (exact != null) return exact;
        if (PHYSICAL_TYPES.contains(logicalId)) return physicalFallback(logicalId);
        return null;
    }

    public int size() {
        return profiles.size();
    }

    public boolean reload() {
        try (InputStream input = plugin.getResource("workbenches.yml")) {
            Map<String, Profile> next = new HashMap<>();
            if (input != null) {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(input, StandardCharsets.UTF_8));
                ConfigurationSection root = yaml.getConfigurationSection("workbenches");
                if (root != null) {
                    for (String logicalId : root.getKeys(false)) {
                        ConfigurationSection section = root.getConfigurationSection(logicalId);
                        if (section == null || !validId(logicalId)) continue;
                        String type = normalize(section.getString("type", ""));
                        if (!PHYSICAL_TYPES.contains(type)) continue;
                        int width = clamp(section.getInt("width", defaultWidth(type)), 1, 4);
                        int depth = clamp(section.getInt("depth", defaultDepth(type)), 1, 4);
                        int height = clamp(section.getInt("height", defaultHeight(type)), 1, 4);
                        next.put(normalize(logicalId), new Profile(
                                normalize(logicalId), type, width, depth, height,
                                displayName(logicalId, type)));
                    }
                }
            }
            for (String type : PHYSICAL_TYPES) {
                next.putIfAbsent(type, physicalFallback(type));
            }
            profiles = Map.copyOf(next);
            plugin.getLogger().info("[TaczBridge] Loaded " + profiles.size()
                    + " workbench profile(s).");
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[TaczBridge] Failed to load workbenches.yml; keeping previous snapshot: "
                    + e.getMessage());
            return false;
        }
    }

    public static boolean isPhysicalType(String id) {
        return PHYSICAL_TYPES.contains(normalize(id));
    }

    private static Profile physicalFallback(String type) {
        String normalized = normalize(type);
        String logicalId = switch (normalized) {
            case "tacz:workbench_a" -> "tacz:ammo_workbench";
            case "tacz:workbench_c" -> "tacz:attachment_workbench";
            default -> "tacz:gun_smith_table";
        };
        return new Profile(logicalId, normalized,
                defaultWidth(normalized), defaultDepth(normalized), defaultHeight(normalized),
                displayName(logicalId, normalized));
    }

    private static int defaultWidth(String type) {
        return switch (type) {
            case "tacz:workbench_b", "tacz:gun_smith_table" -> 2;
            default -> 1;
        };
    }

    private static int defaultDepth(String type) {
        return 1;
    }

    private static int defaultHeight(String type) {
        return "tacz:workbench_c".equals(type) ? 2 : 1;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean validId(String id) {
        return id != null && IDENTIFIER.matcher(id).matches();
    }

    private static String normalize(String id) {
        return id == null ? "" : id.toLowerCase(Locale.ROOT);
    }

    private static String displayName(String logicalId, String physicalType) {
        String id = logicalId == null ? "" : logicalId.toLowerCase(Locale.ROOT);
        if (id.endsWith(":gun_smith_table") || "tacz:gun_smith_table".equals(id)) return "TACZ 枪械工作台";
        if (id.endsWith(":ammo_workbench") || "tacz:workbench_a".equals(physicalType)) return "TACZ 弹药工作台";
        if (id.endsWith(":attachment_workbench") || "tacz:workbench_c".equals(physicalType)) return "TACZ 配件工作台";
        if ("tacz:workbench_b".equals(physicalType)) return "TACZ 综合工作台";
        int colon = id.indexOf(':');
        String namespace = colon > 0 ? id.substring(0, colon) : "tacz";
        String path = colon > 0 ? id.substring(colon + 1) : id;
        return "TACZ " + namespace + " 工作台 (" + path + ")";
    }

    public record Profile(String logicalId, String type, int width, int depth, int height,
                          String displayName) {}
}
