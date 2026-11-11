package cn.yaoguang.taczbridge.cs2data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;

/** Loads v3 weapon JSON plus the TACZ gunId mapping. */
public final class Cs2WeaponRegistry {
    public static final String CLASSPATH_ROOT = "/cs2weapons";
    public static final String DATA_FOLDER = "cs2weapons";

    private final Map<String, Cs2WeaponDefinition> byId = new LinkedHashMap<>();
    private GunIdMapper mapper = new GunIdMapper(new JsonObject());

    public int size() { return byId.size(); }

    public @Nullable Cs2WeaponDefinition get(String weaponId) {
        return weaponId == null ? null : byId.get(weaponId);
    }

    public @Nullable Cs2WeaponDefinition resolveGun(@Nullable String gunId) {
        String weaponId = mapper.weaponId(gunId);
        return weaponId == null ? null : byId.get(weaponId);
    }

    public GunIdMapper mapper() { return mapper; }

    public static Cs2WeaponRegistry load(Plugin plugin) {
        Cs2WeaponRegistry registry = new Cs2WeaponRegistry();
        try {
            seedDataFolder(plugin);
            Path root = plugin.getDataFolder().toPath().resolve(DATA_FOLDER);
            if (Files.isRegularFile(root.resolve("weapons.json"))) {
                registry.loadFromDirectory(root);
            } else {
                registry.loadFromClasspathInternal();
            }
            plugin.getLogger().info("[TaczBridge] CS2 v3 weapons loaded: " + registry.size());
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "[TaczBridge] CS2 v3 weapon load failed; YAML fallback remains active: " + e.getMessage(), e);
        }
        return registry;
    }

    public static Cs2WeaponRegistry loadFromClasspath() throws IOException {
        Cs2WeaponRegistry registry = new Cs2WeaponRegistry();
        registry.loadFromClasspathInternal();
        return registry;
    }

    void loadFromDirectory(Path root) throws IOException {
        mapper = new GunIdMapper(readFile(root.resolve("mappings/tacz_gun_ids.json")));
        JsonObject index = readFile(root.resolve("weapons.json"));
        if (!index.has("weapons")) return;
        for (var element : index.getAsJsonArray("weapons")) {
            String id = element.getAsJsonObject().get("id").getAsString();
            Path file = root.resolve("weapons").resolve(id + ".json");
            if (Files.isRegularFile(file)) {
                Cs2WeaponDefinition definition = Cs2WeaponParser.parse(readFile(file));
                byId.put(definition.id, definition);
            }
        }
    }

    private void loadFromClasspathInternal() throws IOException {
        mapper = new GunIdMapper(readClasspath(CLASSPATH_ROOT + "/mappings/tacz_gun_ids.json"));
        JsonObject index = readClasspath(CLASSPATH_ROOT + "/weapons.json");
        if (!index.has("weapons")) return;
        for (var element : index.getAsJsonArray("weapons")) {
            String id = element.getAsJsonObject().get("id").getAsString();
            Cs2WeaponDefinition definition = Cs2WeaponParser.parse(
                    readClasspath(CLASSPATH_ROOT + "/weapons/" + id + ".json"));
            byId.put(definition.id, definition);
        }
    }

    private static void seedDataFolder(Plugin plugin) {
        String[] seeds = {
                "cs2weapons/weapons.json",
                "cs2weapons/mappings/tacz_gun_ids.json",
                "cs2weapons/global/conversion.json",
                "cs2weapons/global/hitboxes.json",
                "cs2weapons/global/damage_pipeline.json"
        };
        for (String seed : seeds) {
            if (plugin.getResource(seed) != null && !new java.io.File(plugin.getDataFolder(), seed).exists()) {
                plugin.saveResource(seed, false);
            }
        }
        JsonObject index;
        try {
            index = readClasspath(CLASSPATH_ROOT + "/weapons.json");
        } catch (IOException ignored) {
            return;
        }
        if (!index.has("weapons")) return;
        for (var element : index.getAsJsonArray("weapons")) {
            String id = element.getAsJsonObject().get("id").getAsString();
            String path = "cs2weapons/weapons/" + id + ".json";
            if (plugin.getResource(path) != null && !new java.io.File(plugin.getDataFolder(), path).exists()) {
                plugin.saveResource(path, false);
            }
        }
    }

    private static JsonObject readFile(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static JsonObject readClasspath(String path) throws IOException {
        InputStream stream = Cs2WeaponRegistry.class.getResourceAsStream(path);
        if (stream == null) throw new IOException("missing classpath resource " + path);
        try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
