package cn.yaoguang.csgoarena.storage;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigUpgradeTest {
    private static YamlConfiguration resource(String name) throws Exception {
        try (var in = new InputStreamReader(ConfigUpgradeTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(in);
        }
    }

    private static Map<Object, Object> entry(YamlConfiguration cfg, String category, String gunId) {
        for (Map<?, ?> entry : cfg.getMapList("weapons." + category)) {
            if (gunId.equals(entry.get("gunId"))) return new LinkedHashMap<>(entry);
        }
        return null;
    }

    private static void change(YamlConfiguration cfg, String category, String gunId, String field, Object value) {
        List<Map<?, ?>> list = new ArrayList<>();
        for (Map<?, ?> entry : cfg.getMapList("weapons." + category)) {
            Map<Object, Object> copy = new LinkedHashMap<>(entry);
            if (gunId.equals(copy.get("gunId"))) copy.put(field, value);
            list.add(copy);
        }
        cfg.set("weapons." + category, list);
    }

    @Test
    void aFileNobodyTouchedBecomesTheNewOne() throws Exception {
        for (String[] file : new String[][]{{"upgrade/shop-6.yml", "shop.yml", "catalog-version"},
                {"upgrade/economy-1.yml", "economy.yml", "economy-version"}}) {
            YamlConfiguration fresh = resource(file[1]);
            assertEquals(List.of(), ConfigUpgrade.carryOver(resource(file[0]), resource(file[0]), fresh, file[2]));
            assertEquals(resource(file[1]).saveToString(), fresh.saveToString());
        }
    }

    @Test
    void moneyTheOwnerChangedStays() throws Exception {
        YamlConfiguration mine = resource("upgrade/economy-1.yml");
        mine.set("kill-bonus.smg", 650);
        mine.set("loser-escalation", List.of(1500, 2000));
        YamlConfiguration fresh = resource("economy.yml");
        List<String> kept = ConfigUpgrade.carryOver(mine, resource("upgrade/economy-1.yml"), fresh, "economy-version");
        assertEquals(650, fresh.getInt("kill-bonus.smg"));
        assertEquals(List.of(1500, 2000), fresh.getIntegerList("loser-escalation"));
        assertEquals(resource("economy.yml").getInt("economy-version"), fresh.getInt("economy-version"));
        assertEquals(50, fresh.getInt("ct-kill-team-bonus"), "what is new comes with it");
        assertEquals(2, kept.size(), kept.toString());
    }

    @Test
    void theShopKeepsPricesAdditionsAndRemovals() throws Exception {
        YamlConfiguration mine = resource("upgrade/shop-6.yml");
        change(mine, "SNIPER", "cs2_wt:awp", "price", 4500);
        List<Map<?, ?>> gear = new ArrayList<>(mine.getMapList("weapons.GEAR"));
        gear.removeIf(entry -> "DEFUSE_KIT".equals(entry.get("gunId")));
        gear.add(Map.of("gunId", "my:shield", "price", 1100));
        mine.set("weapons.GEAR", gear);
        List<String> namespaces = new ArrayList<>(mine.getStringList("allow-namespaces"));
        namespaces.add("my");
        mine.set("allow-namespaces", namespaces);
        mine.set("open-item.slot", 7);

        YamlConfiguration fresh = resource("shop.yml");
        List<String> kept = ConfigUpgrade.carryOver(mine, resource("upgrade/shop-6.yml"), fresh, "catalog-version");
        assertEquals(4500, entry(fresh, "SNIPER", "cs2_wt:awp").get("price"));
        assertEquals(null, entry(fresh, "GEAR", "DEFUSE_KIT"));
        assertEquals(1100, entry(fresh, "GEAR", "my:shield").get("price"));
        assertEquals(5, entry(fresh, "GEAR", "x27:zeusx27").get("limit-per-round"), "not touched, so the new limit");
        assertEquals(resource("shop.yml").getMapList("weapons.RIFLE"), fresh.getMapList("weapons.RIFLE"));
        assertTrue(fresh.getStringList("allow-namespaces").containsAll(List.of("my", "lradd", "zyadd", "cs2_wt")));
        assertEquals(7, fresh.getInt("open-item.slot"));
        assertEquals(cn.yaoguang.csgoarena.shop.ShopCatalogPolicy.CATALOG_VERSION, fresh.getInt("catalog-version"));
        assertFalse(kept.contains("catalog-version"));
        assertEquals(5, kept.size(), kept.toString());
    }
}
