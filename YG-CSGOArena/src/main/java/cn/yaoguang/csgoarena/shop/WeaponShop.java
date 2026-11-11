package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.logging.Logger;

/**
 * Loads and provides weapon shop entries from {@code shop.yml}.
 *
 * <p>Match shops only accept CS2 gun / knife pack IDs. Vanilla TACZ guns are ignored.
 */
public final class WeaponShop {

    private static final Logger LOG = Logger.getLogger("YG-CSGOArena");

    private final Plugin plugin;

    private Map<WeaponCategory, List<ShopEntry>> byCategory = Map.of();
    private Map<String, WeaponCategory> categoryIndex = Map.of();
    private Set<String> allowedNamespaces = ShopCatalogPolicy.DEFAULT_NAMESPACES;

    private final Map<Team, String> defaultKnife  = new EnumMap<>(Team.class);
    private final Map<Team, String> defaultPistol = new EnumMap<>(Team.class);

    private boolean shopOpenEnabled = true;
    private int shopOpenSlot = ShopOpenItem.DEFAULT_SLOT;
    private Material shopOpenMaterial = Material.EMERALD;
    private String shopOpenName = "§a装备菜单";
    private List<String> shopOpenLore = List.of("§7仅冻结阶段可用", "§e右键打开购买菜单");

    private WeaponGiverPort weaponGiver;

    public WeaponShop(Plugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), "shop.yml");
        if (!file.exists()) plugin.saveResource("shop.yml", false);
        else {
            YamlConfiguration existing = YamlConfiguration.loadConfiguration(file);
            if (existing.getInt("catalog-version", 0) < ShopCatalogPolicy.CATALOG_VERSION) {
                plugin.saveResource("shop.yml", true);
                LOG.info("[Shop] Updated shop.yml to catalog-version " + ShopCatalogPolicy.CATALOG_VERSION);
            }
        }

        FileConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource("shop.yml")) {
            if (in != null) cfg.setDefaults(
                    YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (Exception ignored) {}

        Set<String> namespaces = new LinkedHashSet<>();
        for (String ns : cfg.getStringList("allow-namespaces")) {
            if (ns != null && !ns.isBlank()) namespaces.add(ns.toLowerCase(Locale.ROOT));
        }
        allowedNamespaces = namespaces.isEmpty()
                ? ShopCatalogPolicy.DEFAULT_NAMESPACES : Set.copyOf(namespaces);

        ConfigurationSection open = cfg.getConfigurationSection("open-item");
        shopOpenEnabled = open == null || open.getBoolean("enabled", true);
        shopOpenSlot = open == null ? ShopOpenItem.DEFAULT_SLOT : open.getInt("slot", ShopOpenItem.DEFAULT_SLOT);
        shopOpenMaterial = parseMaterial(open == null ? null : open.getString("material"), Material.EMERALD);
        shopOpenName = color(open == null ? "&a装备菜单" : open.getString("name", "&a装备菜单"));
        shopOpenLore = colorList(open == null ? List.of("&7仅冻结阶段可用", "&e右键打开购买菜单")
                : open.getStringList("lore"));

        Map<WeaponCategory, List<ShopEntry>> newByCategory = new EnumMap<>(WeaponCategory.class);
        Map<String, WeaponCategory> newIndex = new HashMap<>();
        int skipped = 0;

        ConfigurationSection weapons = cfg.getConfigurationSection("weapons");
        if (weapons != null) {
            for (String catName : weapons.getKeys(false)) {
                WeaponCategory cat;
                try { cat = WeaponCategory.valueOf(catName.toUpperCase(Locale.ROOT)); }
                catch (IllegalArgumentException e) {
                    LOG.warning("[Shop] Unknown category: " + catName); continue;
                }
                List<Map<?, ?>> entries = weapons.getMapList(catName);
                List<ShopEntry> list = new ArrayList<>();
                for (Map<?, ?> m : entries) {
                    String gunId = str(m, "gunId");
                    if (gunId == null || gunId.isEmpty()) continue;
                    if (!ShopCatalogPolicy.isAllowed(gunId, allowedNamespaces)) {
                        skipped++;
                        LOG.warning("[Shop] Ignored non-CS2 pack entry: " + gunId);
                        continue;
                    }
                    String name  = str(m, "displayName");
                    if (name == null) name = formatId(gunId);
                    int price    = ShopCatalogPolicy.effectivePrice(cat, num(m, "price"));
                    String teamS = str(m, "team");
                    Team teamOnly = null;
                    if ("T".equalsIgnoreCase(teamS))  teamOnly = Team.T;
                    if ("CT".equalsIgnoreCase(teamS)) teamOnly = Team.CT;
                    ShopDelivery delivery = parseDelivery(str(m, "delivery"), cat, gunId);
                    int limit = m.get("limit-per-round") instanceof Number n
                            ? n.intValue()
                            : (cat == WeaponCategory.GRENADE ? 1 : 0);
                    list.add(new ShopEntry(gunId, name, price, cat, teamOnly, delivery, limit));
                    newIndex.put(gunId, cat);
                }
                newByCategory.put(cat, Collections.unmodifiableList(list));
            }
        }

        ConfigurationSection dl = cfg.getConfigurationSection("default-loadout");
        defaultKnife.clear();
        defaultPistol.clear();
        if (dl != null) {
            for (Team t : Team.values()) {
                ConfigurationSection ts = dl.getConfigurationSection(t.name());
                if (ts == null) continue;
                String k = ts.getString("knife");
                String p = ts.getString("pistol");
                if (k != null && ShopCatalogPolicy.isAllowed(k, allowedNamespaces)) defaultKnife.put(t, k);
                if (p != null && ShopCatalogPolicy.isAllowed(p, allowedNamespaces)) defaultPistol.put(t, p);
            }
        }

        byCategory = Collections.unmodifiableMap(newByCategory);
        categoryIndex = Collections.unmodifiableMap(newIndex);
        LOG.info("[Shop] Loaded " + newIndex.size() + " CS2 catalog entries"
                + (skipped == 0 ? "." : " (" + skipped + " non-CS2 entries ignored)."));
    }

    public List<ShopEntry> forTeam(WeaponCategory cat, Team team) {
        return byCategory.getOrDefault(cat, List.of()).stream()
                .filter(e -> e.availableFor(team))
                .toList();
    }

    public List<ShopEntry> forCategory(WeaponCategory cat) {
        return byCategory.getOrDefault(cat, List.of());
    }

    public Optional<ShopEntry> find(String gunId) {
        if (gunId == null) return Optional.empty();
        return byCategory.values().stream().flatMap(Collection::stream)
                .filter(entry -> entry.gunId().equals(gunId)).findFirst();
    }

    public WeaponCategory categoryFor(String gunId) {
        if (gunId == null) return WeaponCategory.RIFLE;
        WeaponCategory cat = categoryIndex.get(gunId);
        return cat != null ? cat : ShopCatalogPolicy.guessCategory(gunId);
    }

    public LoadoutSlot slotFor(String itemId) {
        return ShopCatalogPolicy.slotFor(categoryFor(itemId), itemId);
    }

    public String extractGunId(ItemStack item) {
        return weaponGiver == null ? null : weaponGiver.extractGunId(item);
    }

    public String kitIdentity(ItemStack item) {
        return weaponGiver == null ? null : weaponGiver.readKitIdentity(item);
    }

    public String defaultKnife(Team team) {
        return defaultKnife.getOrDefault(team,
                team == Team.T ? "cs2knife:t_knife" : "cs2knife:ct_knife");
    }

    public String defaultPistol(Team team) {
        return defaultPistol.getOrDefault(team,
                team == Team.T ? "cs2guns:glock_17_gold" : "cs2guns:usp_naodong");
    }

    public boolean shopOpenEnabled() { return shopOpenEnabled; }
    public int shopOpenSlot() { return shopOpenSlot; }

    public ItemStack createShopOpenItem() {
        return ShopOpenItem.create(plugin, shopOpenMaterial, shopOpenName, shopOpenLore);
    }

    public void setWeaponGiver(WeaponGiverPort giver) {
        this.weaponGiver = giver;
    }

    public Set<String> allowedNamespaces() {
        return allowedNamespaces;
    }

    private static ShopDelivery parseDelivery(String raw, WeaponCategory cat, String gunId) {
        if (raw == null || raw.isBlank()) return ShopCatalogPolicy.deliveryFor(cat, gunId);
        try { return ShopDelivery.valueOf(raw.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { return ShopCatalogPolicy.deliveryFor(cat, gunId); }
    }

    private static Material parseMaterial(String raw, Material fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try { return Material.valueOf(raw.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { return fallback; }
    }

    private static String color(String value) {
        return value == null ? "" : value.replace('&', '§');
    }

    private static List<String> colorList(List<String> lines) {
        if (lines == null || lines.isEmpty()) return List.of();
        return lines.stream().map(WeaponShop::color).toList();
    }

    private static String str(Map<?, ?> m, String key) {
        Object v = m.get(key);
        return v instanceof String s ? s : null;
    }

    private static int num(Map<?, ?> m, String key) {
        Object v = m.get(key);
        return v instanceof Number n ? n.intValue() : 0;
    }

    private static String formatId(String id) {
        String local = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        String[] parts = local.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1));
        }
        return sb.toString();
    }
}
