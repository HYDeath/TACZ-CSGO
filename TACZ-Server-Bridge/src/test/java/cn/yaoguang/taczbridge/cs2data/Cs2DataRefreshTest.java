package cn.yaoguang.taczbridge.cs2data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2DataRefreshTest {
    private static void writeIndex(Path dataFolder, String json) throws IOException {
        Path root = dataFolder.resolve(Cs2WeaponRegistry.DATA_FOLDER);
        Files.createDirectories(root.resolve("weapons"));
        Files.writeString(root.resolve("weapons.json"), json);
        Files.writeString(root.resolve("weapons/ak_47.json"), "{}");
    }

    @Test
    void anOlderDataFolderIsMovedAsideSoTheUpdateReachesTheServer(@TempDir Path dataFolder) throws IOException {
        writeIndex(dataFolder, "{\"schema_version\": 3, \"weapons\": []}");
        assertEquals("cs2weapons.bak", Cs2WeaponRegistry.refreshStaleData(dataFolder, 2).getFileName().toString());
        assertFalse(Files.exists(dataFolder.resolve("cs2weapons")));
        assertTrue(Files.isRegularFile(dataFolder.resolve("cs2weapons.bak/weapons/ak_47.json")));
    }

    @Test
    void aCurrentOrNewerFolderIsLeftAlone(@TempDir Path dataFolder) throws IOException {
        writeIndex(dataFolder, "{\"schema_version\": 3, \"data_revision\": 2, \"weapons\": []}");
        assertNull(Cs2WeaponRegistry.refreshStaleData(dataFolder, 2));
        assertTrue(Files.isRegularFile(dataFolder.resolve("cs2weapons/weapons.json")));
    }

    @Test
    void aSecondUpdateKeepsTheOlderBackup(@TempDir Path dataFolder) throws IOException {
        writeIndex(dataFolder, "{\"weapons\": []}");
        assertNotNull(Cs2WeaponRegistry.refreshStaleData(dataFolder, 2));
        writeIndex(dataFolder, "{\"data_revision\": 2, \"weapons\": []}");
        assertNotNull(Cs2WeaponRegistry.refreshStaleData(dataFolder, 3));
        assertFalse(Files.readString(dataFolder.resolve("cs2weapons.bak/weapons.json")).contains("data_revision"));
        assertTrue(Files.readString(dataFolder.resolve("cs2weapons.bak2/weapons.json")).contains("data_revision"));
    }

    /** Writes a folder the way the server has it: the old defaults, or the bundled data. */
    private static void write(Path root, JsonObject files) throws IOException {
        for (var file : files.entrySet()) {
            Path target = root.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue().toString());
        }
    }

    private static JsonObject bundled(JsonObject names) throws IOException {
        JsonObject files = new JsonObject();
        for (String name : names.keySet()) {
            try (var stream = Cs2WeaponRegistry.class.getResourceAsStream(Cs2WeaponRegistry.CLASSPATH_ROOT + "/" + name)) {
                files.add(name, JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        return files;
    }

    @Test
    void anUntouchedOldFolderBecomesExactlyTheNewData(@TempDir Path dataFolder) throws IOException {
        for (int revision = 1; revision <= 4; revision++) {
            JsonObject defaults = Cs2WeaponRegistry.defaultsOf(revision);
            Path old = dataFolder.resolve("old" + revision);
            Path root = dataFolder.resolve("new" + revision);
            write(old, defaults);
            write(root, bundled(defaults));
            assertEquals(List.of(), Cs2WeaponRegistry.keepOwnerValues(old, root, defaults));
        }
    }

    @Test
    void aNumberTheOwnerChangedStaysAndTheRestIsUpdated(@TempDir Path dataFolder) throws IOException {
        for (int revision = 1; revision <= 4; revision++) keepsAChangedNumber(dataFolder.resolve(String.valueOf(revision)), revision);
    }

    private static void keepsAChangedNumber(Path dataFolder, int revision) throws IOException {
        JsonObject defaults = Cs2WeaponRegistry.defaultsOf(revision);
        JsonObject mine = defaults.deepCopy();
        mine.getAsJsonObject("weapons/ak_47.json").getAsJsonObject("damage").addProperty("base", 50);
        Path old = dataFolder.resolve("old");
        Path root = dataFolder.resolve("new");
        write(old, mine);
        Files.writeString(old.resolve("weapons/my_gun.json"), "{\"id\": \"my_gun\"}");
        JsonObject fresh = bundled(defaults);
        write(root, fresh);
        assertEquals(List.of("weapons/ak_47.json: damage.base", "weapons/my_gun.json"),
                Cs2WeaponRegistry.keepOwnerValues(old, root, defaults));
        JsonObject expected = fresh.getAsJsonObject("weapons/ak_47.json").deepCopy();
        expected.getAsJsonObject("damage").addProperty("base", 50);
        assertEquals(expected, JsonParser.parseString(Files.readString(root.resolve("weapons/ak_47.json"))));
        assertTrue(Files.exists(root.resolve("weapons/my_gun.json")));
    }

    @Test
    void theDefaultsOfEveryEarlierRevisionAreBundled() throws IOException {
        JsonObject index;
        try (var stream = Cs2WeaponRegistry.class.getResourceAsStream("/cs2weapons/weapons.json")) {
            index = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        for (int revision = 1; revision < Cs2WeaponRegistry.revision(index); revision++) {
            assertNotNull(Cs2WeaponRegistry.defaultsOf(revision), "revision " + revision);
        }
        assertNull(Cs2WeaponRegistry.defaultsOf(0));
    }

    @Test
    void theBundledDataCarriesARevision() throws IOException {
        Cs2WeaponRegistry registry = Cs2WeaponRegistry.loadFromClasspath();
        assertEquals(34, registry.size());
        // zyadd and the mcs2 AK skins were added to the mapping in revision 2
        assertEquals("ump_45", registry.resolveGun("zyadd:ump45_fushe").id);
        assertEquals("ak_47", registry.resolveGun("mcs2:cs_ak_elite_build").id);
    }
}
