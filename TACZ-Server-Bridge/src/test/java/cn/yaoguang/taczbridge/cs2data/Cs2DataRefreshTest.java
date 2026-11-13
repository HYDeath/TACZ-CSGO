package cn.yaoguang.taczbridge.cs2data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        assertTrue(Cs2WeaponRegistry.refreshStaleData(dataFolder, 2));
        assertFalse(Files.exists(dataFolder.resolve("cs2weapons")));
        assertTrue(Files.isRegularFile(dataFolder.resolve("cs2weapons.bak/weapons/ak_47.json")));
    }

    @Test
    void aCurrentOrNewerFolderIsLeftAlone(@TempDir Path dataFolder) throws IOException {
        writeIndex(dataFolder, "{\"schema_version\": 3, \"data_revision\": 2, \"weapons\": []}");
        assertFalse(Cs2WeaponRegistry.refreshStaleData(dataFolder, 2));
        assertTrue(Files.isRegularFile(dataFolder.resolve("cs2weapons/weapons.json")));
    }

    @Test
    void aSecondUpdateReplacesTheOldBackup(@TempDir Path dataFolder) throws IOException {
        writeIndex(dataFolder, "{\"weapons\": []}");
        assertTrue(Cs2WeaponRegistry.refreshStaleData(dataFolder, 2));
        writeIndex(dataFolder, "{\"data_revision\": 2, \"weapons\": []}");
        assertTrue(Cs2WeaponRegistry.refreshStaleData(dataFolder, 3));
        assertTrue(Files.readString(dataFolder.resolve("cs2weapons.bak/weapons.json")).contains("data_revision"));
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
