package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.csgoarena.storage.ConfigUpgrade;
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

    /** The names up to version 8, and what the same things are called now. */
    private static final Map<String, String> RENAMED = Map.of(
            "Desert Eagle", "沙漠之鹰", "Desert Eagle 火焰", "沙漠之鹰 火焰", "Desert Eagle 纵横", "沙漠之鹰 纵横",
            "Desert Eagle 巨蟒", "沙漠之鹰 巨蟒", "Galil AR", "加利尔 AR", "闪光弹", "闪光震撼弹",
            "凯夫拉护甲", "防弹背心", "凯夫拉+头盔", "防弹衣和头盔", "电击枪 Zeus x27", "宙斯 x27");

    private static final Map<String, String> RENAMED_IN_VERSION_12 = Map.of("T 默认小刀", "潜伏者默认小刀", "CT 默认小刀", "保卫者默认小刀");

    /** Skins that had the name of another one; now they are called as in their packs. */
    private static final Map<String, String> RENAMED_IN_VERSION_13 = Map.of(
            "M4A4 飞翠流玉", "M4A4 反冲精英", "M4A4 福寿万疆", "M4A4 辐射危机", "M4A1-S 太希", "M4A1-S 苔藓石英",
            "MP5-SD 碳元", "MP5-SD 探员", "蝴蝶刀 石墨烯", "蝴蝶刀 渐变", "蝴蝶刀 表面淬火", "蝴蝶刀 纯红",
            "蝴蝶刀 深红之网", "蝴蝶刀 狩猎网格", "M9 大马多普勒", "M9 伽玛多普勒", "M9 潮湿", "M9 深红之网");

    private static final Set<String> SINCE_VERSION_10 = Set.of("cs2_wt:cz75", "cs2_wt:ssg08", "cs2_wt:g3sg1", "cs2_wt:scar_20",
            "lradd:pp19", "tacz:m249");
    private static final Set<String> SINCE_VERSION_11 = Set.of("lrtactical:molotov", "lrtactical:incendiary_grenade", "lrtactical:decoy_grenade");

    /**
     * Version 8: a Zeus can be bought five times a round. Version 9: the names of CS2. Version 10: the guns that were
     * missing. Version 11: the grenades that were missing. Version 12: the names of the sides. Version 13: the right names of nine skins. Nothing else in the file changes, and neither does a name the owner has chosen.
     *
     * @param bundled the shop of this build
     */
    static void upgradeFromVersion7(FileConfiguration cfg, ConfigurationSection bundled) {
        int version = cfg.getInt("catalog-version");
        boolean oldZeus = version < 8;
        cfg.set("catalog-version", ShopCatalogPolicy.CATALOG_VERSION);
        ConfigurationSection weapons = cfg.getConfigurationSection("weapons");
        if (weapons == null) return;
        for (String category : weapons.getKeys(false)) {
            List<Map<?, ?>> entries = new ArrayList<>();
            for (Map<?, ?> entry : weapons.getMapList(category)) {
                Map<Object, Object> copy = new java.util.LinkedHashMap<>(entry);
                if (oldZeus && ShopCatalogPolicy.isZeus(String.valueOf(copy.get("gunId")))
                        && Integer.valueOf(1).equals(copy.get("limit-per-round"))) {
                    copy.put("limit-per-round", 5);
                }
                if (version < 9) copy.computeIfPresent("displayName", (field, name) -> RENAMED.getOrDefault(String.valueOf(name), String.valueOf(name)));
                if (version < 12) copy.computeIfPresent("displayName", (field, name) -> RENAMED_IN_VERSION_12.getOrDefault(String.valueOf(name), String.valueOf(name)));
                if (version < 13) copy.computeIfPresent("displayName", (field, name) -> RENAMED_IN_VERSION_13.getOrDefault(String.valueOf(name), String.valueOf(name)));
                entries.add(copy);
            }
            if (!entries.isEmpty()) weapons.set(category, entries);
        }
        for (String category : bundled.getConfigurationSection("weapons").getKeys(false)) {
            List<Map<?, ?>> entries = new ArrayList<>(weapons.getMapList(category));
            boolean more = false;
            for (Map<?, ?> entry : bundled.getMapList("weapons." + category)) {
                // What came with an earlier version and is not there now, the owner has taken out.
                String id = String.valueOf(entry.get("gunId"));
                if (!(version < 11 && SINCE_VERSION_11.contains(id)) && !(version < 10 && SINCE_VERSION_10.contains(id))
                        || entries.stream().anyMatch(own -> entry.get("gunId").equals(own.get("gunId")))) continue;
                more |= entries.add(entry);
            }
            if (more) weapons.set(category, entries);
        }
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), "shop.yml");
        if (!file.exists()) plugin.saveResource("shop.yml", false);
        else {
            YamlConfiguration existing = YamlConfiguration.loadConfiguration(file);
            int version = existing.getInt("catalog-version", 0);
            if (version >= 7 && version < ShopCatalogPolicy.CATALOG_VERSION) {
                try (InputStream in = plugin.getResource("shop.yml")) {
                    upgradeFromVersion7(existing, YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
                    existing.save(file);
                    LOG.info("[Shop] shop.yml updated to catalog-version " + ShopCatalogPolicy.CATALOG_VERSION
                            + "; your own changes were kept.");
                } catch (java.io.IOException e) {
                    LOG.warning("[Shop] Could not update shop.yml: " + e.getMessage());
                }
            } else if (version < ShopCatalogPolicy.CATALOG_VERSION) {
                try {
                    List<String> kept = ConfigUpgrade.replace(plugin, "shop.yml",
                            version == 6 ? "upgrade/shop-6.yml" : null, "catalog-version");
                    LOG.info("[Shop] shop.yml updated to catalog-version " + ShopCatalogPolicy.CATALOG_VERSION
                            + "; the previous file is shop.yml.bak" + (kept.isEmpty() ? "" : "; kept what you had changed: "
                            + String.join(", ", kept)));
                } catch (java.io.IOException e) {
                    LOG.warning("[Shop] Could not update shop.yml (" + e.getMessage() + ") - keeping the old file.");
                }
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

    /** What this side can buy in a room with these rules. */
    public List<ShopEntry> forTeam(WeaponCategory cat, Team team, cn.yaoguang.csgoarena.domain.MatchRules rules) {
        return forTeam(cat, team).stream().filter(entry -> WeaponGroupPolicy.allows(rules, entry)).toList();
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
