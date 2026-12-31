package cn.yaoguang.csgoarena.shop;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RoundPurchaseLedgerTest {
    private final UUID player = UUID.randomUUID();

    @Test
    void whatIsGivenBackCanBeBoughtAgain() {
        RoundPurchaseLedger ledger = new RoundPurchaseLedger("round-1");
        var flash = new RoundPurchaseLedger.Purchase("lrtactical:flash_grenade", 200, false, false);
        ledger.add(player, flash, true);
        ledger.add(player, flash, true);
        assertEquals(2, ledger.count(player, flash.itemId()));
        assertEquals(2, ledger.grenades(player));
        assertTrue(ledger.remove(player, ledger.last(player, flash.itemId()).orElseThrow(), true));
        assertEquals(1, ledger.count(player, flash.itemId()));
        assertEquals(1, ledger.grenades(player));
        assertTrue(ledger.remove(player, flash, true));
        assertFalse(ledger.remove(player, flash, true), "every purchase is refunded once");
        assertTrue(ledger.last(player, flash.itemId()).isEmpty());
    }

    @Test
    void anOldShopFileOnlyGetsTheNewZeusLimitAndNames() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("catalog-version", 7);
        cfg.set("weapons.GEAR", List.of(
                Map.of("gunId", "DEFUSE_KIT", "price", 350, "limit-per-round", 1),
                Map.of("gunId", "x27:zeusx27", "displayName", "电击枪 Zeus x27", "price", 150, "limit-per-round", 1)));
        cfg.set("weapons.GRENADE", List.of(Map.of("gunId", "lrtactical:flash_grenade", "displayName", "我的闪光弹", "price", 200)));
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(
                WeaponShop.class.getResourceAsStream("/shop.yml"), java.nio.charset.StandardCharsets.UTF_8));
        cfg.set("weapons.SNIPER", List.of(Map.of("gunId", "cs2_wt:ssg08", "price", 1500)));
        WeaponShop.upgradeFromVersion7(cfg, bundled);
        assertEquals(List.of("cs2_wt:ssg08", "cs2_wt:g3sg1", "cs2_wt:scar_20"),
                cfg.getMapList("weapons.SNIPER").stream().map(entry -> entry.get("gunId")).toList(), "the AWP was taken out, so it stays out");
        assertEquals(1500, cfg.getMapList("weapons.SNIPER").getFirst().get("price"), "the owner had it already");
        assertEquals(1300, cfg.getMapList("weapons.SMG").getFirst().get("price"));
        assertEquals(ShopCatalogPolicy.CATALOG_VERSION, cfg.getInt("catalog-version"));
        assertEquals("宙斯 x27", cfg.getMapList("weapons.GEAR").get(1).get("displayName"));
        assertEquals("我的闪光弹", cfg.getMapList("weapons.GRENADE").getFirst().get("displayName"), "a name the owner chose stays");
        List<Map<?, ?>> gear = cfg.getMapList("weapons.GEAR");
        assertEquals(1, gear.get(0).get("limit-per-round"));
        assertEquals(350, gear.get(0).get("price"));
        assertEquals(5, gear.get(1).get("limit-per-round"));
        assertEquals(150, gear.get(1).get("price"), "a price the owner changed stays");
        cfg.set("catalog-version", 8);
        cfg.set("weapons.GEAR", List.of(Map.of("gunId", "x27:zeusx27", "limit-per-round", 1)));
        WeaponShop.upgradeFromVersion7(cfg, bundled);
        assertEquals(1, cfg.getMapList("weapons.GEAR").getFirst().get("limit-per-round"), "in version 8 the owner wanted it so");
        cfg.set("catalog-version", 10);
        cfg.set("weapons.SNIPER", List.of(Map.of("gunId", "cs2_wt:awp", "displayName", "电击枪 Zeus x27", "price", 4750)));
        cfg.set("weapons.GRENADE", List.of(Map.of("gunId", "lrtactical:m67", "price", 300)));
        WeaponShop.upgradeFromVersion7(cfg, bundled);
        assertEquals("电击枪 Zeus x27", cfg.getMapList("weapons.SNIPER").getFirst().get("displayName"), "whoever has an old name now has chosen it");
        assertEquals(1, cfg.getMapList("weapons.SNIPER").size(), "what came with version 10 and is gone was taken out");
        assertEquals(List.of("lrtactical:m67", "lrtactical:molotov", "lrtactical:incendiary_grenade", "lrtactical:decoy_grenade"),
                cfg.getMapList("weapons.GRENADE").stream().map(entry -> entry.get("gunId")).toList());
        cfg.set("catalog-version", 11);
        cfg.set("weapons.GRENADE", List.of(Map.of("gunId", "lrtactical:m67", "price", 300)));
        cfg.set("weapons.KNIFE", List.of(Map.of("gunId", "cs2knife:t_knife", "displayName", "T 默认小刀"), Map.of("gunId", "cs2knife:ct_knife", "displayName", "我的刀")));
        WeaponShop.upgradeFromVersion7(cfg, bundled);
        assertEquals(1, cfg.getMapList("weapons.GRENADE").size(), "what came with version 11 and is gone was taken out");
        assertEquals(List.of("潜伏者默认小刀", "我的刀"), cfg.getMapList("weapons.KNIFE").stream().map(entry -> entry.get("displayName")).toList());
        cfg.set("catalog-version", 12);
        cfg.set("weapons.KNIFE", List.of(Map.of("gunId", "cs2knife:butterfly_knife_web", "displayName", "蝴蝶刀 深红之网"),
                Map.of("gunId", "cs2knife:m9_wet", "displayName", "M9 潮湿"), Map.of("gunId", "cs2knife:m9", "displayName", "我的 M9")));
        WeaponShop.upgradeFromVersion7(cfg, bundled);
        assertEquals(List.of("蝴蝶刀 狩猎网格", "M9 深红之网", "我的 M9"), cfg.getMapList("weapons.KNIFE").stream().map(entry -> entry.get("displayName")).toList());
    }
}
