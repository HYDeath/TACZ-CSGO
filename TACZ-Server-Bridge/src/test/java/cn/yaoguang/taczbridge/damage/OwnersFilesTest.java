package cn.yaoguang.taczbridge.damage;

import cn.yaoguang.taczbridge.item.MetadataConfigLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** An update may replace an old table, but the numbers of the owner are never lost. */
class OwnersFilesTest {
    private static final String OLD = """
            schema-version: 1
            default:
              damage: 7.5
            guns:
              "tacz:ak47":
                damage: 12
                head: 3
            """;

    private static List<Path> copies(Path folder) throws Exception {
        try (var files = Files.list(folder)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".old")).toList();
        }
    }

    @Test
    void theOldTableIsKeptBesideTheNewOne(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("gun_damage.yml"), OLD);
        var plugin = OutsideGuns.plugin(folder);
        var loaded = MetadataConfigLoader.load(plugin, "gun_damage.yml").configuration();
        assertEquals(9.0, loaded.getDouble("guns.tacz:ak47.damage"));
        List<Path> kept = copies(folder);
        assertEquals(1, kept.size());
        assertTrue(kept.getFirst().getFileName().toString().matches("gun_damage\\.yml\\.\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d\\.old"));
        assertEquals(OLD, Files.readString(kept.getFirst()));
        // The second start finds the new table: no further copy.
        MetadataConfigLoader.load(plugin, "gun_damage.yml");
        assertEquals(1, copies(folder).size());
    }

    @Test
    void theAmmoTableIsKeptToo(@TempDir Path folder) throws Exception {
        String old = "schema-version: 0\nguns:\n  \"tacz:ak47\":\n    capacity: 99\n";
        Files.writeString(folder.resolve("gun_ammo.yml"), old);
        MetadataConfigLoader.load(OutsideGuns.plugin(folder), "gun_ammo.yml");
        assertEquals(1, copies(folder).size());
        assertEquals(old, Files.readString(copies(folder).getFirst()));
    }

    @Test
    void withoutACopyNothingIsReplaced(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("gun_damage.yml");
        Files.writeString(file, OLD);
        assumeTrue(folder.toFile().setWritable(false) && !Files.isWritable(folder));
        try {
            var loaded = MetadataConfigLoader.load(OutsideGuns.plugin(folder), "gun_damage.yml").configuration();
            assertEquals(12.0, loaded.getDouble("guns.tacz:ak47.damage"));
            assertEquals(7.5, loaded.getDouble("default.damage"));
            assertEquals(OLD, Files.readString(file));
        } finally {
            folder.toFile().setWritable(true);
        }
        assertEquals(0, copies(folder).size());
    }

    @Test
    void aTableOfTheSameVersionIsNeverTouched(@TempDir Path folder) throws Exception {
        var plugin = OutsideGuns.plugin(folder);
        MetadataConfigLoader.load(plugin, "gun_damage.yml");
        String own = Files.readString(folder.resolve("gun_damage.yml")).replaceFirst("damage: 9\\b", "damage: 11");
        Files.writeString(folder.resolve("gun_damage.yml"), own);
        MetadataConfigLoader.load(plugin, "gun_damage.yml");
        assertEquals(own, Files.readString(folder.resolve("gun_damage.yml")));
        assertEquals(0, copies(folder).size());
    }
}
