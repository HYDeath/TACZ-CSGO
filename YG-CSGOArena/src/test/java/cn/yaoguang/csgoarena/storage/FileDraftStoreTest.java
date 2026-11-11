package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.RoomDraft;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileDraftStoreTest {

    @TempDir Path temp;

    @Test
    void draftSurvivesReload() {
        FileDraftStore store = new FileDraftStore(temp.toFile());
        RoomDraft draft = new RoomDraft("dust2", "world");
        draft.displayName("Dust II").limits(2, 10).targetWins(8).timings(15, 115, 40);
        RoomDraft.Point lobby = new RoomDraft.Point("world", 1, 64, 2, 90f, 0f);
        draft.setLobby(lobby);
        draft.addTSpawn(new RoomDraft.Point("world", -80, 64, 0, 0f, 0f));
        draft.bounds(new RoomDraft.Point("world", -100, 0, -100, 0f, 0f),
                new RoomDraft.Point("world", 100, 128, 100, 0f, 0f));
        draft.basedOnFingerprint("published-v1");
        store.save(draft);

        FileDraftStore reloaded = new FileDraftStore(temp.toFile());
        RoomDraft loaded = reloaded.find("dust2").orElseThrow();
        assertEquals("Dust II", loaded.displayName());
        assertEquals(1, loaded.tSpawns().size());
        assertEquals(64, loaded.lobby().y(), 0.001);
        assertEquals("published-v1", loaded.basedOnFingerprint());
        assertEquals(1, reloaded.list().size());
        reloaded.delete("dust2");
        assertTrue(new FileDraftStore(temp.toFile()).list().isEmpty());
    }
}
