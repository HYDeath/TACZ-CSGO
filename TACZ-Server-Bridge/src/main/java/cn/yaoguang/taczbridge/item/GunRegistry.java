package cn.yaoguang.taczbridge.item;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Loads and caches the gun → CustomModelData mapping from {@code guns.yml}.
 *
 * <p>The YAML format is:
 * <pre>
 * guns:
 *   tacz:ak47:
 *     customModelData: 1001
 *   tacz:m4a1:
 *     customModelData: 1002
 *   tacz:awp:
 *     customModelData: 1003
 * </pre>
 *
 * <p>If a gun ID is not listed, {@link #getCustomModelData(String)} returns
 * the configured {@code default-cmd} value (default 1000).
 */
public final class GunRegistry {

    private static final Logger LOGGER = Logger.getLogger("TACZServerBridge");

    private final TaczBridgePlugin plugin;
    private final Map<String, Integer> cmdMap = new HashMap<>();
    private final Map<String, String> displayNameMap = new HashMap<>();
    private int defaultCmd = 1000;

    public GunRegistry(TaczBridgePlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    // ── Public API ───────────────────────────────────────────────────────────

    /**
     * Returns the CustomModelData float value for {@code gunId}, or the
     * configured default if the gun is not registered.
     */
    public int getCustomModelData(String gunId) {
        return cmdMap.getOrDefault(gunId, defaultCmd);
    }

    /** Returns an explicitly configured display name, or {@code null} for client-localized names. */
    public String getDisplayName(String gunId) {
        String name = displayNameMap.get(gunId);
        return name == null || name.isEmpty() ? null : name;
    }

    /** Returns all gun IDs known to this registry (for tab-completion). */
    public List<String> getKnownGunIds() {
        return new ArrayList<>(cmdMap.keySet());
    }

    /** Reloads {@code guns.yml} from disk. */
    public void reload() {
        cmdMap.clear();
        displayNameMap.clear();
        File file = new File(plugin.getDataFolder(), "guns.yml");
        // Always overwrite from the bundled resource so new gun entries in the JAR
        // are never silently lost behind a stale on-disk file.  If you need custom
        // entries, add them to src/main/resources/guns.yml and rebuild.
        plugin.saveResource("guns.yml", true);
        FileConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        defaultCmd = cfg.getInt("default-cmd", 1000);
        var guns = cfg.getConfigurationSection("guns");
        if (guns == null) {
            LOGGER.info("[TaczBridge] guns.yml: no 'guns' section found.");
            return;
        }
        for (String key : guns.getKeys(false)) {
            int cmd = guns.getInt(key + ".customModelData", defaultCmd);
            cmdMap.put(key, cmd);
            String displayName = guns.getString(key + ".displayName", null);
            if (displayName != null && !displayName.isEmpty()) {
                displayNameMap.put(key, displayName);
            }
        }
        LOGGER.info("[TaczBridge] Loaded " + cmdMap.size() + " gun(s) from guns.yml.");
    }
}
