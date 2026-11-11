package cn.yaoguang.taczbridge.resource;

import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.stream.Stream;

/**
 * Loads gunpack data from the gunpacks directory
 * Scans for JSON files in data/{namespace}/index/ and data/{namespace}/data/ directories
 */
public class GunPackLoader {
    private final Plugin plugin;
    private final File gunpacksDir;

    // Map<DataType, Map<NamespacedId, JsonString>>
    private final Map<DataType, Map<String, String>> loadedData = new HashMap<>();

    public GunPackLoader(Plugin plugin) {
        this.plugin = plugin;
        this.gunpacksDir = new File(plugin.getDataFolder(), "gunpacks");

        // Initialize maps for each data type we need
        for (DataType type : DataType.values()) {
            loadedData.put(type, new HashMap<>());
        }
    }

    /**
     * Load all gunpack data from the gunpacks directory
     * Expected structure: gunpacks/{namespace}/data/{namespace}/index/guns/*.json
     */
    public void loadAll() {
        if (!gunpacksDir.exists()) {
            plugin.getLogger().warning("Gunpacks directory not found: " + gunpacksDir.getAbsolutePath());
            plugin.getLogger().warning("Please copy gunpack folders to: " + gunpacksDir.getAbsolutePath());
            gunpacksDir.mkdirs();
            return;
        }

        File[] namespaceDirs = gunpacksDir.listFiles(File::isDirectory);
        if (namespaceDirs == null || namespaceDirs.length == 0) {
            plugin.getLogger().warning("No gunpacks found in: " + gunpacksDir.getAbsolutePath());
            return;
        }

        plugin.getLogger().info("Scanning gunpacks directory: " + gunpacksDir.getAbsolutePath());

        for (File namespaceDir : namespaceDirs) {
            String namespace = namespaceDir.getName();
            loadNamespace(namespace, namespaceDir);
        }

        // Log summary
        int gunIndexCount = loadedData.get(DataType.GUN_INDEX).size();
        int gunDataCount = loadedData.get(DataType.GUN_DATA).size();
        plugin.getLogger().info(String.format("Loaded gunpack data: %d gun indices, %d gun data files",
            gunIndexCount, gunDataCount));
    }

    private void loadNamespace(String namespace, File namespaceDir) {
        File dataDir = new File(namespaceDir, "data/" + namespace);
        if (!dataDir.exists()) {
            plugin.getLogger().warning("No data directory found for namespace: " + namespace);
            return;
        }

        // Load gun index files: data/{namespace}/index/guns/*.json
        File gunIndexDir = new File(dataDir, "index/guns");
        if (gunIndexDir.exists()) {
            loadJsonFiles(gunIndexDir, namespace, DataType.GUN_INDEX);
        }

        // Load gun data files: data/{namespace}/data/guns/*.json
        File gunDataDir = new File(dataDir, "data/guns");
        if (gunDataDir.exists()) {
            loadJsonFiles(gunDataDir, namespace, DataType.GUN_DATA);
        }

        // Load attachment index: data/{namespace}/index/attachments/*.json
        File attachmentIndexDir = new File(dataDir, "index/attachments");
        if (attachmentIndexDir.exists()) {
            loadJsonFiles(attachmentIndexDir, namespace, DataType.ATTACHMENT_INDEX);
        }

        // Load attachment data: data/{namespace}/data/attachments/*.json
        File attachmentDataDir = new File(dataDir, "data/attachments");
        if (attachmentDataDir.exists()) {
            loadJsonFiles(attachmentDataDir, namespace, DataType.ATTACHMENT_DATA);
        }

        // Load ammo index: data/{namespace}/index/ammo/*.json
        File ammoIndexDir = new File(dataDir, "index/ammo");
        if (ammoIndexDir.exists()) {
            loadJsonFiles(ammoIndexDir, namespace, DataType.AMMO_INDEX);
        }

        // Load melee index: data/{namespace}/index/melee/*.json
        File meleeIndexDir = new File(dataDir, "index/melee");
        if (meleeIndexDir.exists()) {
            loadJsonFiles(meleeIndexDir, namespace, DataType.MELEE_INDEX);
        }

        // Load throwable index: data/{namespace}/index/throwable/*.json
        File throwableIndexDir = new File(dataDir, "index/throwable");
        if (throwableIndexDir.exists()) {
            loadJsonFiles(throwableIndexDir, namespace, DataType.THROWABLE_INDEX);
        }
    }

    private void loadJsonFiles(File directory, String namespace, DataType dataType) {
        try (Stream<Path> paths = Files.walk(directory.toPath())) {
            paths.filter(Files::isRegularFile)
                 .filter(p -> p.toString().endsWith(".json"))
                 .forEach(path -> {
                     try {
                         String fileName = path.getFileName().toString();
                         String name = fileName.substring(0, fileName.length() - 5); // Remove .json
                         String namespacedId = namespace + ":" + name;

                         String json = Files.readString(path, StandardCharsets.UTF_8);
                         loadedData.get(dataType).put(namespacedId, json);

                     } catch (IOException e) {
                         plugin.getLogger().log(Level.WARNING, "Failed to read JSON file: " + path, e);
                     }
                 });
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to scan directory: " + directory, e);
        }
    }

    /**
     * Get all loaded data
     * @return Map<DataType, Map<NamespacedId, JsonString>>
     */
    public Map<DataType, Map<String, String>> getLoadedData() {
        return loadedData;
    }

    /**
     * Check if any gun data was loaded
     */
    public boolean hasGunData() {
        return !loadedData.get(DataType.GUN_INDEX).isEmpty() &&
               !loadedData.get(DataType.GUN_DATA).isEmpty();
    }
}
