package cn.yaoguang.taczbridge.cs2data;

import cn.yaoguang.csgoarena.economy.EconomyConfig;
import cn.yaoguang.csgoarena.shop.ShopCatalogPolicy;
import cn.yaoguang.csgoarena.shop.WeaponCategory;
import cn.yaoguang.taczbridge.integration.CsgoSniperScopePolicy;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shop of the match plugin against the numbers of CS2. */
class ShopGunsTest {
    private static final Path DATA = Path.of("../cs2-weapon-schema-v3");

    private static YamlConfiguration yaml(Path file) throws Exception {
        return YamlConfiguration.loadConfiguration(new StringReader(Files.readString(file)));
    }

    private static JsonObject json(String name) throws Exception {
        return JsonParser.parseString(Files.readString(DATA.resolve(name))).getAsJsonObject();
    }

    @Test
    void everyGunCostsAndPaysWhatItDoesInCs2() throws Exception {
        GunIdMapper mapper = new GunIdMapper(json("mappings/tacz_gun_ids.json"));
        YamlConfiguration shop = yaml(Path.of("../YG-CSGOArena/src/main/resources/shop.yml"));
        EconomyConfig economy = EconomyConfig.fromYaml(yaml(Path.of("../YG-CSGOArena/src/main/resources/economy.yml")));
        YamlConfiguration ammo = yaml(Path.of("src/main/resources/gun_ammo.yml"));
        YamlConfiguration damage = yaml(Path.of("src/main/resources/gun_damage.yml"));
        YamlConfiguration parts = yaml(Path.of("src/main/resources/attachments.yml"));
        YamlConfiguration guns = yaml(Path.of("src/main/resources/guns.yml"));
        TreeSet<String> sold = new TreeSet<>();
        for (WeaponCategory category : new WeaponCategory[]{WeaponCategory.PISTOL, WeaponCategory.RIFLE, WeaponCategory.SNIPER,
                WeaponCategory.SMG, WeaponCategory.SHOTGUN}) {
            for (Map<?, ?> entry : shop.getMapList("weapons." + category)) {
                String id = String.valueOf(entry.get("gunId"));
                String weapon = mapper.weaponId(id);
                assertNotNull(weapon, id);
                sold.add(weapon);
                JsonObject cs2 = json("weapons/" + weapon + ".json");
                JsonObject money = cs2.getAsJsonObject("economy");
                assertEquals(money.get("price").getAsInt(), entry.get("price"), id);
                assertEquals(money.get("kill_award").getAsInt(), economy.killBonusFor(category, id), id);
                Object side = entry.get("team");
                assertEquals(cs2.get("team").getAsString(), side == null ? "both" : side.toString().toLowerCase(), id);
                assertTrue(ShopCatalogPolicy.isAllowed(id, null), id);
                assertEquals(category, ShopCatalogPolicy.guessCategory(id), id);
                for (YamlConfiguration file : new YamlConfiguration[]{ammo, damage, parts}) {
                    assertTrue(file.getConfigurationSection("guns").getKeys(false).contains(id), id);
                }
                // The guns of the default pack have no model number of their own.
                if (!id.startsWith("tacz:")) assertTrue(guns.getConfigurationSection("guns").getKeys(false).contains(id), id);
                String scope = parts.getString("guns." + id + ".builtin.SCOPE");
                if (category == WeaponCategory.SNIPER) {
                    assertEquals(scope, CsgoSniperScopePolicy.scopeId(id, gun -> scope), id);
                    assertNotNull(scope, id);
                }
            }
        }
        // Nobody of us has a model for the others.
        TreeSet<String> all = new TreeSet<>();
        for (var weapon : json("weapons.json").getAsJsonArray("weapons")) all.add(weapon.getAsJsonObject().get("id").getAsString());
        all.removeAll(sold);
        all.remove("zeus_x27");
        assertEquals("[dual_berettas, five_seven, mp7, negev, p2000, r8_revolver, tec_9]", all.toString());
    }

    @Test
    void theM249OfTheDefaultPackIsOneOfCs2OnlyInAMatch() throws Exception {
        Cs2WeaponRegistry registry = Cs2WeaponRegistry.loadFromClasspath();
        assertEquals("m249", registry.resolveGun("tacz:m249").id);
        assertNull(registry.outsideMatch("tacz:m249"));
        assertNull(registry.outsideMatch("lradd:pp19"));
        assertEquals("ak_47", registry.outsideMatch("cs2_wt:ak47").id);
    }
}
