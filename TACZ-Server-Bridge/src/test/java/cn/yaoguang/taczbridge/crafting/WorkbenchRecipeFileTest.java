package cn.yaoguang.taczbridge.crafting;

import cn.yaoguang.taczbridge.crafting.WorkbenchRecipeStore.Ingredient;
import cn.yaoguang.taczbridge.crafting.WorkbenchRecipeStore.Recipe;
import cn.yaoguang.taczbridge.crafting.WorkbenchRecipeStore.ResultType;
import cn.yaoguang.taczbridge.item.GunIdResolver;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The recipes as they are shipped. */
class WorkbenchRecipeFileTest {
    private static final Path RESOURCES = Path.of("src/main/resources");
    /** TACZ_PACKS: another folder with the packs, for a checkout that has only a part of them. */
    private static final Path PACKS = Path.of(System.getenv().getOrDefault("TACZ_PACKS",
            "../TACZ-Refabricated-26.3/src/main/resources/assets/tacz/custom"));

    private static YamlConfiguration yaml(String name) throws IOException {
        return YamlConfiguration.loadConfiguration(new StringReader(Files.readString(RESOURCES.resolve(name))));
    }

    private static Map<String, Recipe> recipes(List<String> problems) throws IOException {
        return WorkbenchRecipeStore.parse(yaml("workbench_recipes.yml").getConfigurationSection("recipes"),
                material -> true, problems::add);
    }

    private static Map<Set<Material>, Integer> rows(Recipe recipe) {
        return recipe.ingredients().stream().filter(row -> !row.isProxy())
                .collect(Collectors.toMap(Ingredient::materials, Ingredient::count));
    }

    @Test
    void everyRecipeLoads() throws IOException {
        List<String> problems = new ArrayList<>();
        assertEquals(484, recipes(problems).size());
        assertEquals(List.of(), problems);
    }

    @Test
    void everyWoodCounts() throws IOException {
        Map<String, Recipe> recipes = recipes(new ArrayList<>());
        Set<Material> logs = materials("_LOG", "_WOOD", "_STEM", "_HYPHAE");
        logs.removeIf(material -> Set.of("MUSHROOM_STEM", "MELON_STEM", "PUMPKIN_STEM", "ATTACHED_MELON_STEM",
                "ATTACHED_PUMPKIN_STEM", "BIG_DRIPLEAF_STEM").contains(material.name()));
        assertTrue(logs.contains(Material.PALE_OAK_LOG) && logs.contains(Material.STRIPPED_WARPED_HYPHAE));
        assertEquals(30, rows(recipes.get("cs2_wt:gun/ak47")).get(logs));
        assertNotNull(rows(recipes.get("bluearchive:gun/mika")).get(materials("_PLANKS")));
    }

    private static Set<Material> materials(String... endings) {
        return Arrays.stream(Material.values()).filter(material -> !material.name().startsWith("LEGACY_"))
                .filter(material -> Arrays.stream(endings).anyMatch(material.name()::endsWith))
                .collect(Collectors.toSet());
    }

    @Test
    void theTwoGunsThatWereMissingAreThere() throws IOException {
        Map<String, Recipe> recipes = recipes(new ArrayList<>());
        assertEquals(96, rows(recipes.get("vvipx:gun/cbjdf")).get(Set.of(Material.SPIDER_EYE)));
        Map<Set<Material>, Integer> qbz = rows(recipes.get("vvip:gun/qbz03jsqw"));
        assertEquals(264, qbz.get(Set.of(Material.ROTTEN_FLESH)));
        assertEquals(3, qbz.get(Set.of(Material.POTION)));
        assertEquals(3, qbz.get(Set.of(Material.TOTEM_OF_UNDYING)));
        assertEquals(3, qbz.get(Set.of(Material.POPPY)));
    }

    /** The pack of the M95 asks for netherite twice, 9 and 50. */
    @Test
    void theSameMaterialIsAskedForOnce() throws IOException {
        assertEquals(59, rows(recipes(new ArrayList<>()).get("tacz:gun/m95")).get(Set.of(Material.NETHERITE_INGOT)));
    }

    @Test
    void everyMaterialHasAName() throws IOException {
        for (Recipe recipe : recipes(new ArrayList<>()).values()) {
            for (Ingredient row : recipe.ingredients()) {
                if (row.isProxy()) assertTrue(!IngredientNames.proxy(row.proxyType(), row.proxyId()).equals(row.proxyId()), row.proxyId());
                else if (row.materials().size() == 1) assertTrue(IngredientNames.knows(row.materials().iterator().next().name()), recipe.id());
            }
        }
    }

    @Test
    void everyGunHasItsAmmoAndDamage() throws IOException {
        Set<String> without = new TreeSet<>();
        for (String file : new String[]{"gun_ammo.yml", "gun_damage.yml"}) {
            Set<String> known = yaml(file).getConfigurationSection("guns").getKeys(false);
            for (Recipe recipe : recipes(new ArrayList<>()).values()) {
                if (recipe.result().type() == ResultType.GUN && !known.contains(recipe.result().id())) without.add(recipe.result().id());
            }
        }
        // The pack has the recipes of these three but not the guns; no client shows them.
        assertEquals(Set.of("mcs2:cs_glock_lamp", "mcs2:cs_glock_light", "mcs2:cs_glock_redapple"), without);
        YamlConfiguration ammo = yaml("gun_ammo.yml");
        assertEquals("tacz:308", ammo.getString("guns.tacz:minigun.ammo-id"));
        assertEquals(1200, ammo.getInt("guns.tacz:minigun.rpm"));
    }

    @Test
    void oneBadRecipeDoesNotTakeTheOthersAway() {
        String good = "    ingredients: [{count: 2, materials: [IRON_INGOT]}]\n    result: {type: AMMO, id: \"a:b\", count: 5}\n";
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new StringReader("recipes:\n"
                + "  \"a:good\":\n" + good
                + "  \"a:nothing\":\n    ingredients: []\n    result: {type: AMMO, id: \"a:b\"}\n"
                + "  \"a:type\":\n    ingredients: [{count: 2, materials: [IRON_INGOT]}]\n    result: {type: HOUSE, id: \"a:b\"}\n"
                + "  \"a:material\":\n    ingredients: [{count: 2, materials: [NO_SUCH_THING]}]\n    result: {type: AMMO, id: \"a:b\"}\n"
                + "  \"a:wood\":\n    ingredients: [{count: 2, materials: [NO_SUCH_LOG, OAK_LOG]}]\n    result: {type: AMMO, id: \"a:b\"}\n"));
        List<String> problems = new ArrayList<>();
        Map<String, Recipe> recipes = WorkbenchRecipeStore.parse(yaml.getConfigurationSection("recipes"), material -> true, problems::add);
        assertEquals(Set.of("a:good", "a:wood"), recipes.keySet());
        assertEquals(Set.of(Material.OAK_LOG), recipes.get("a:wood").ingredients().getFirst().materials());
        assertEquals(3, problems.stream().filter(problem -> problem.startsWith("skipped ")).count(), problems.toString());
    }

    @Test
    void aRecipeIsFoundByItsIdOrWithTheHashOfABuildAndNoOtherWay() throws IOException {
        Map<String, Recipe> recipes = recipes(new ArrayList<>());
        assertEquals("tacz:gun/ak47", WorkbenchRecipeStore.find(recipes, "tacz:gun/ak47").id());
        assertEquals("cs2_wt:gun/ak47", WorkbenchRecipeStore.find(recipes, "cs2_wt:gun/ak47-0123456789ab").id());
        assertNull(WorkbenchRecipeStore.find(recipes, "other:gun/ak47"));
        assertNull(WorkbenchRecipeStore.find(recipes, "cs2_wt:melee/ak47"));
    }

    /** The ids a client makes out of the packs: namespace and the path below the folder of the recipes. */
    @Test
    void everyTableRecipeOfThePacksIsFound() throws IOException {
        assumeTrue(Files.isDirectory(PACKS.resolve("vvipm/data")), "the packs are not checked out here, or not all of them");
        Map<String, Recipe> recipes = recipes(new ArrayList<>());
        Set<String> unknown = new TreeSet<>();
        int found = 0;
        for (Path pack : list(PACKS)) {
            for (Path namespace : list(pack.resolve("data"))) {
                for (String folder : new String[]{"recipe", "recipes"}) {
                    Path root = namespace.resolve(folder);
                    if (!Files.isDirectory(root)) continue;
                    List<Path> files;
                    try (Stream<Path> walk = Files.walk(root)) {
                        files = walk.filter(file -> file.toString().endsWith(".json")).toList();
                    }
                    for (Path file : files) {
                        if (!Files.readString(file).contains("\"tacz:gun_smith_table_crafting\"")) continue;
                        String path = root.relativize(file).toString().replace('\\', '/');
                        String id = namespace.getFileName() + ":" + path.substring(0, path.length() - ".json".length());
                        if (WorkbenchRecipeStore.find(recipes, id) == null) unknown.add(GunIdResolver.stripBuildSuffix(id));
                        else found++;
                    }
                }
            }
        }
        // Items of another mod, which this server cannot make and the table does not show.
        assertEquals(Set.of("vvipm:melee/bs", "vvipm:melee/jg", "vvipm:melee/nbe", "vvipm:melee/sf"), unknown);
        assertTrue(found >= recipes.size(), found + " found");
    }

    private static List<Path> list(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(Files::isDirectory).toList();
        }
    }
}
