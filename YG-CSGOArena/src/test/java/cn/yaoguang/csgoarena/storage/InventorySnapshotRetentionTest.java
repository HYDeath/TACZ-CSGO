package cn.yaoguang.csgoarena.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class InventorySnapshotRetentionTest {
    @TempDir Path temp;

    @Test
    void keepsNewestTenRecentBackups() throws Exception {
        File player = Files.createDirectory(temp.resolve("player")).toFile();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 12; i++) Files.writeString(player.toPath().resolve((now - i) + "-op.yml"), "completed-at: " + (now - i));

        InventorySnapshotStore.prunePlayerHistory(player, now);

        assertEquals(10, player.listFiles((dir, name) -> name.endsWith(".yml")).length);
        assertFalse(player.toPath().resolve((now - 10) + "-op.yml").toFile().exists());
        assertFalse(player.toPath().resolve((now - 11) + "-op.yml").toFile().exists());
        assertTrue(player.toPath().resolve(now + "-op.yml").toFile().exists());
    }

    @Test
    void deletesBackupsAtLeastThirtyDaysOld() throws Exception {
        File player = Files.createDirectory(temp.resolve("player")).toFile();
        long now = System.currentTimeMillis();
        long old = now - java.time.Duration.ofDays(30).toMillis();
        Files.writeString(player.toPath().resolve(old + "-old.yml"), "completed-at: " + old);
        Files.writeString(player.toPath().resolve(now + "-new.yml"), "completed-at: " + now);

        InventorySnapshotStore.prunePlayerHistory(player, now);

        assertFalse(player.toPath().resolve(old + "-old.yml").toFile().exists());
        assertTrue(player.toPath().resolve(now + "-new.yml").toFile().exists());
    }

    @Test
    void listsNewestBackupAsSlotOne() throws Exception {
        File player = Files.createDirectory(temp.resolve("slots")).toFile();
        long now = System.currentTimeMillis();
        Files.writeString(player.toPath().resolve((now - 2000) + "-old.yml"), "old");
        Files.writeString(player.toPath().resolve((now - 1000) + "-mid.yml"), "mid");
        Files.writeString(player.toPath().resolve(now + "-new.yml"), "new");

        var files = InventorySnapshotStore.listHistoryFiles(player, now);

        assertEquals(3, files.size());
        assertEquals(now + "-new.yml", files.get(0).getName());
        assertEquals((now - 1000) + "-mid.yml", files.get(1).getName());
        assertEquals((now - 2000) + "-old.yml", files.get(2).getName());
    }

    @Test
    void ignoresMalformedHistoryInsteadOfDeletingIt() throws Exception {
        File player = Files.createDirectory(temp.resolve("player")).toFile();
        File malformed = player.toPath().resolve("unknown.yml").toFile();
        Files.writeString(malformed.toPath(), "not-completed: true");

        InventorySnapshotStore.prunePlayerHistory(player, System.currentTimeMillis());

        assertTrue(malformed.exists());
    }
}
