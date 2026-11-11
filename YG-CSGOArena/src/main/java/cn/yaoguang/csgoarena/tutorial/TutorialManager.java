package cn.yaoguang.csgoarena.tutorial;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.logging.Logger;

/**
 * Manages hot-reloadable YAML tutorial pages for players and admins.
 *
 * <p>Pages live in <code>plugins/YG-CSGOArena/tutorials/{player,admin}/</code>.
 * On first load the defaults are copied from the JAR. The command
 * <code>/csgo help reload</code> (permission {@code csgo.admin}) re-reads
 * the data folder without restarting the server.
 *
 * <p>Each YAML file represents one page:
 * <pre>
 * title: "§e基础操作"
 * lines:
 *   - "§7► 按 §fR §7换弹"
 *   - "§7► 按 §fG §7投掷手雷"
 * </pre>
 */
public final class TutorialManager {

    public record Page(String fileName, String title, List<String> lines) {}

    private final JavaPlugin plugin;
    private final Logger log;

    private final List<Page> playerPages = new ArrayList<>();
    private final List<Page> adminPages  = new ArrayList<>();

    private static final String DIR_PLAYER = "tutorials/player";
    private static final String DIR_ADMIN  = "tutorials/admin";

    public TutorialManager(JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.log    = plugin.getLogger();
    }

    // ── Load / reload ─────────────────────────────────────────────────────────

    /** Copy defaults then load all pages. Call once on onEnable. */
    public void load() {
        copyDefaults(DIR_PLAYER);
        copyDefaults(DIR_ADMIN);
        reload();
    }

    /**
     * Re-read all pages from disk without restarting.
     * Returns the number of pages successfully loaded (player + admin combined).
     */
    public int reload() {
        playerPages.clear();
        adminPages.clear();
        int count = 0;
        count += readDir(new File(plugin.getDataFolder(), DIR_PLAYER), playerPages);
        count += readDir(new File(plugin.getDataFolder(), DIR_ADMIN),  adminPages);
        log.info("[Tutorial] Loaded " + playerPages.size() + " player pages, "
                + adminPages.size() + " admin pages.");
        return count;
    }

    // ── Accessors ────────────────────────────────────────────────────────────

    public List<Page> playerPages() { return Collections.unmodifiableList(playerPages); }
    public List<Page> adminPages()  { return Collections.unmodifiableList(adminPages); }

    public Optional<Page> playerPage(int index) {
        return index >= 1 && index <= playerPages.size()
                ? Optional.of(playerPages.get(index - 1)) : Optional.empty();
    }

    public Optional<Page> adminPage(int index) {
        return index >= 1 && index <= adminPages.size()
                ? Optional.of(adminPages.get(index - 1)) : Optional.empty();
    }

    public int playerPageCount() { return playerPages.size(); }
    public int adminPageCount()  { return adminPages.size(); }

    // ── Internals ────────────────────────────────────────────────────────────

    private int readDir(File dir, List<Page> target) {
        if (!dir.isDirectory()) return 0;
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return 0;
        Arrays.sort(files, Comparator.comparing(File::getName));
        int loaded = 0;
        for (File f : files) {
            try {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(f);
                String title = yaml.getString("title", f.getName());
                List<String> lines = yaml.getStringList("lines");
                target.add(new Page(f.getName(), title, List.copyOf(lines)));
                loaded++;
            } catch (Exception ex) {
                log.warning("[Tutorial] Failed to load " + f.getName() + ": " + ex.getMessage());
            }
        }
        return loaded;
    }

    /** Copy bundled default YAML files from the JAR to the data folder if absent. */
    private void copyDefaults(String subDir) {
        // The plugin's saveResource cannot iterate JARs; we use known file names embedded in resources.
        String[] defaults = defaultFiles(subDir);
        for (String name : defaults) {
            String resourcePath = subDir + "/" + name;
            File target = new File(plugin.getDataFolder(), resourcePath);
            if (!target.exists()) {
                try (InputStream in = plugin.getResource(resourcePath)) {
                    if (in == null) continue;
                    plugin.saveResource(resourcePath, false);
                } catch (Exception ex) {
                    log.warning("[Tutorial] Could not copy default " + resourcePath + ": " + ex.getMessage());
                }
            }
        }
    }

    private static String[] defaultFiles(String subDir) {
        if (subDir.equals(DIR_PLAYER)) return new String[]{"01_basics.yml", "02_weapons.yml", "03_economy.yml"};
        if (subDir.equals(DIR_ADMIN))  return new String[]{"01_overview.yml", "02_commands.yml"};
        return new String[0];
    }
}
