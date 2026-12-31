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
    /** The seeded files of every earlier {@code data_revision}, one bundle per revision. */
    private static final String DEFAULTS_ROOT = "/cs2weapons-defaults/";
    private static final com.google.gson.Gson PRETTY =
            new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Map<String, Cs2WeaponDefinition> byId = new LinkedHashMap<>();
    private GunIdMapper mapper = new GunIdMapper(new JsonObject());
    private Cs2Materials materials = new Cs2Materials(null);

    public int size() { return byId.size(); }

    public @Nullable Cs2WeaponDefinition get(String weaponId) {
        return weaponId == null ? null : byId.get(weaponId);
    }

    public @Nullable Cs2WeaponDefinition resolveGun(@Nullable String gunId) {
        String weaponId = mapper.weaponId(gunId);
        return weaponId == null ? null : byId.get(weaponId);
    }

    /** What the CS2 damage model works with outside a match, null when the gun keeps the numbers of its pack there. */
    public @Nullable Cs2WeaponDefinition outsideMatch(@Nullable String gunId) {
        return mapper.matchOnly(gunId) ? null : resolveGun(gunId);
    }

    public GunIdMapper mapper() { return mapper; }

    public Cs2Materials materials() { return materials; }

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
        Path surfaces = root.resolve("global/materials.json");
        if (Files.isRegularFile(surfaces)) materials = new Cs2Materials(readFile(surfaces));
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
        materials = new Cs2Materials(readClasspath(CLASSPATH_ROOT + "/global/materials.json"));
        JsonObject index = readClasspath(CLASSPATH_ROOT + "/weapons.json");
        if (!index.has("weapons")) return;
        for (var element : index.getAsJsonArray("weapons")) {
            String id = element.getAsJsonObject().get("id").getAsString();
            Cs2WeaponDefinition definition = Cs2WeaponParser.parse(
                    readClasspath(CLASSPATH_ROOT + "/weapons/" + id + ".json"));
            byId.put(definition.id, definition);
        }
    }

    /**
     * The data folder copy wins over the bundled data so admins can tune numbers,
     * which also means a plugin update would never reach it. When the bundled
     * {@code data_revision} is newer, the old folder is moved to the first free
     * {@code cs2weapons.bak}, {@code cs2weapons.bak2}, ... and the folder is seeded
     * again; {@link #keepOwnerValues} then puts back what the owner had changed.
     *
     * @return where the stale folder went, null when it is up to date
     */
    static @Nullable Path refreshStaleData(Path dataFolder, int bundledRevision) throws IOException {
        Path root = dataFolder.resolve(DATA_FOLDER);
        Path index = root.resolve("weapons.json");
        if (!Files.isRegularFile(index) || revisionOf(root) >= bundledRevision) return null;
        Path backup = dataFolder.resolve(DATA_FOLDER + ".bak");
        for (int n = 2; Files.exists(backup); n++) backup = dataFolder.resolve(DATA_FOLDER + ".bak" + n);
        Files.move(root, backup);
        return backup;
    }

    /** 0 when the index cannot be read. */
    private static int revisionOf(Path root) {
        try {
            return revision(readFile(root.resolve("weapons.json")));
        } catch (IOException | RuntimeException unreadable) {
            return 0;
        }
    }

    /**
     * Carries the owner's own numbers from the old folder into the freshly seeded one.
     *
     * @param defaults the bundled files of the old revision, by path
     * @return the values that were kept, as {@code file: path}
     */
    static java.util.List<String> keepOwnerValues(Path old, Path root, JsonObject defaults) throws IOException {
        java.util.List<String> kept = new java.util.ArrayList<>();
        java.util.List<Path> files;
        try (var walk = Files.walk(old)) {
            files = walk.filter(path -> path.toString().endsWith(".json") && Files.isRegularFile(path)).sorted().toList();
        }
        for (Path file : files) {
            String name = old.relativize(file).toString().replace('\\', '/');
            Path target = root.resolve(name);
            if (!Files.isRegularFile(target)) {
                // A file of the owner's own.
                Files.createDirectories(target.getParent());
                Files.copy(file, target);
                kept.add(name);
                continue;
            }
            java.util.List<String> values = new java.util.ArrayList<>();
            com.google.gson.JsonElement merged;
            try {
                merged = Cs2DataMerge.merge(defaults.get(name), readFile(file), readFile(target), "", values);
            } catch (RuntimeException broken) {
                continue; // the server could not read it either
            }
            if (values.isEmpty()) continue;
            Files.writeString(target, PRETTY.toJson(merged), StandardCharsets.UTF_8);
            for (String value : values) kept.add(name + ": " + value);
        }
        return kept;
    }

    /** {@code data_revision} of a weapons.json index; files from before the field count as 1. */
    static int revision(JsonObject index) {
        return index != null && index.has("data_revision") ? index.get("data_revision").getAsInt() : 1;
    }

    /** The defaults that shipped with an earlier revision; null when this build does not know them. */
    static @Nullable JsonObject defaultsOf(int revision) {
        try {
            return readClasspath(DEFAULTS_ROOT + revision + ".json");
        } catch (IOException | RuntimeException unknown) {
            return null;
        }
    }

    private static void seedDataFolder(Plugin plugin) {
        Path backup = null;
        try {
            int bundled = revision(readClasspath(CLASSPATH_ROOT + "/weapons.json"));
            backup = refreshStaleData(plugin.getDataFolder().toPath(), bundled);
            if (backup != null) {
                plugin.getLogger().info("[TaczBridge] CS2 weapon data updated to revision " + bundled
                        + "; the previous files are in " + backup.getFileName());
            }
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("[TaczBridge] Could not refresh CS2 weapon data: " + e.getMessage());
        }
        String[] seeds = {
                "cs2weapons/weapons.json",
                "cs2weapons/mappings/tacz_gun_ids.json",
                "cs2weapons/global/conversion.json",
                "cs2weapons/global/hitboxes.json",
                "cs2weapons/global/materials.json",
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
        if (index.has("weapons")) for (var element : index.getAsJsonArray("weapons")) {
            String id = element.getAsJsonObject().get("id").getAsString();
            String path = "cs2weapons/weapons/" + id + ".json";
            if (plugin.getResource(path) != null && !new java.io.File(plugin.getDataFolder(), path).exists()) {
                plugin.saveResource(path, false);
            }
        }
        if (backup != null) keepOwnerValues(plugin, backup);
    }

    private static void keepOwnerValues(Plugin plugin, Path backup) {
        JsonObject defaults = defaultsOf(revisionOf(backup));
        if (defaults == null) {
            plugin.getLogger().warning("[TaczBridge] The old CS2 weapon data has an unknown revision. "
                    + "Numbers you changed were not carried over; they are in " + backup.getFileName());
            return;
        }
        try {
            var kept = keepOwnerValues(backup, plugin.getDataFolder().toPath().resolve(DATA_FOLDER), defaults);
            if (!kept.isEmpty()) {
                plugin.getLogger().info("[TaczBridge] Kept " + kept.size() + " CS2 weapon value(s) you had changed: "
                        + String.join(", ", kept.subList(0, Math.min(20, kept.size())))
                        + (kept.size() > 20 ? ", ..." : ""));
            }
        } catch (IOException e) {
            plugin.getLogger().warning("[TaczBridge] Could not carry over your CS2 weapon values from "
                    + backup.getFileName() + ": " + e.getMessage());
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
