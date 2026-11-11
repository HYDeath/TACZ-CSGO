package cn.yaoguang.taczbridge.item;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/** Loads bundled generated metadata as a baseline, then overlays administrator disk values. */
public final class MetadataConfigLoader {
    public record Result(YamlConfiguration configuration, int supplementedValues,
                         int migratedValues) {}

    private MetadataConfigLoader() {}

    public static Result load(Plugin plugin, String resourceName)
            throws IOException, InvalidConfigurationException {
        YamlConfiguration bundled = new YamlConfiguration();
        try (InputStream stream = plugin.getResource(resourceName)) {
            if (stream == null) throw new IOException("missing bundled resource " + resourceName);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                bundled.load(reader);
            }
        }

        File file = new File(plugin.getDataFolder(), resourceName);
        int bundledSchemaVersion = bundled.getInt("schema-version", 0);
        if (!file.exists()) {
            plugin.saveResource(resourceName, false);
        } else if (resourceName.equals("gun_damage.yml")
                && bundledSchemaVersion > peekSchemaVersion(file)) {
            // 整份弹道表是一份快照。先覆盖磁盘文件再解析，避免旧文件里的重复键在加载时报警，
            // 也不用管理员手动删掉 plugins/YG-TACZServerBridge/gun_damage.yml。
            plugin.saveResource(resourceName, true);
            plugin.getLogger().info("[TaczBridge] Replaced " + resourceName
                    + " with bundled schema " + bundledSchemaVersion + ".");
        }
        YamlConfiguration merged = new YamlConfiguration();
        merged.load(file);
        int diskSchemaVersion = merged.getInt("schema-version", 0);

        int supplemented = 0;
        if ((resourceName.equals("attachments.yml") || resourceName.equals("gun_ammo.yml")
                || resourceName.equals("gun_damage.yml"))
                && bundledSchemaVersion > diskSchemaVersion) {
            // Generated compatibility is one coherent snapshot. Mixing stale per-entry disk data with
            // a new snapshot can keep removed IDs or reject newly supported attachments indefinitely.
            if (resourceName.equals("attachments.yml")) {
                merged.set("attachments", bundled.get("attachments"));
            }
            merged.set("guns", bundled.get("guns"));
            merged.set("aliases", bundled.get("aliases"));
            if ((resourceName.equals("gun_ammo.yml") || resourceName.equals("gun_damage.yml"))
                    && bundled.contains("default")) {
                merged.set("default", bundled.get("default"));
            }
        }
        for (String path : bundled.getKeys(true)) {
            if (!bundled.isConfigurationSection(path) && !merged.contains(path, true)) {
                merged.set(path, bundled.get(path));
                supplemented++;
            }
        }

        int migrated = migrate(resourceName, bundled, merged, diskSchemaVersion);
        if (supplemented > 0 || migrated > 0) merged.save(file);
        return new Result(merged, supplemented, migrated);
    }

    /** Reads only the header so a file with duplicate keys is not parsed. */
    private static int peekSchemaVersion(File file) {
        try (BufferedReader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            String line;
            int checked = 0;
            while ((line = reader.readLine()) != null && checked++ < 40) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("schema-version:")) continue;
                String raw = trimmed.substring("schema-version:".length()).trim();
                try {
                    return Integer.parseInt(raw);
                } catch (NumberFormatException ignored) {
                    return 0;
                }
            }
        } catch (IOException ignored) {
            return 0;
        }
        return 0;
    }

    private static int migrate(String resourceName, YamlConfiguration bundled,
                               YamlConfiguration merged, int diskSchemaVersion) {
        int bundledSchemaVersion = bundled.getInt("schema-version", 0);
        if (bundledSchemaVersion <= diskSchemaVersion) return 0;

        int migrated = 0;
        if (resourceName.equals("gun_damage.yml") && diskSchemaVersion < 2) {
            for (String path : new String[]{
                    "default.normalization.enabled",
                    "default.normalization.health",
                    "default.normalization.scale",
                    "default.normalization.max",
                    "default.hitbox.head",
                    "default.hitbox.chest",
                    "default.hitbox.stomach",
                    "default.hitbox.limb"}) {
                Object value = bundled.get(path);
                if (value != null && !java.util.Objects.equals(value, merged.get(path))) {
                    merged.set(path, value);
                    migrated++;
                }
            }
        }
        merged.set("schema-version", bundledSchemaVersion);
        return migrated + 1;
    }

    public static Map<String, String> aliases(YamlConfiguration configuration) {
        Map<String, String> aliases = new LinkedHashMap<>();
        var section = configuration.getConfigurationSection("aliases");
        if (section == null) return aliases;
        for (String id : section.getKeys(false)) {
            String target = section.getString(id);
            if (target != null && !target.isBlank()) {
                aliases.put(GunIdResolver.normalize(id), GunIdResolver.normalize(target));
            }
        }
        return aliases;
    }
}
