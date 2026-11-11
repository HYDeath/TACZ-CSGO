package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDraft;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftSelectionTest {

    @Test
    void staleFileWithoutFingerprintLosesToPublished() {
        RoomDraft published = published("dust2", -80);
        RoomDraft stale = published("dust2", 0);
        assertFalse(DraftSelection.isContinuation(stale, published));
        assertSame(published, DraftSelection.choose(stale, published, "dust2", "world"));
    }

    @Test
    void continuationFileKeepsInProgressEdits() {
        RoomDraft published = published("dust2", -80);
        RoomDraft file = published("dust2", 12);
        file.basedOnFingerprint(published.geometryFingerprint());
        assertTrue(DraftSelection.isContinuation(file, published));
        assertSame(file, DraftSelection.choose(file, published, "dust2", "world"));
    }

    @Test
    void unpublishedMapUsesFileDraft() {
        RoomDraft file = new RoomDraft("newmap", "world");
        RoomDraft chosen = DraftSelection.choose(file, null, "newmap", "world");
        assertSame(file, chosen);
        assertEquals("fresh", DraftSelection.choose(null, null, "fresh", "world").id());
    }

    @Test
    void leftoverFileFromDeletedPublishStartsClean() {
        RoomDraft leftover = published("dust2", -80);
        leftover.basedOnFingerprint("old-published-v1");
        RoomDraft chosen = DraftSelection.choose(leftover, null, "dust2", "world");
        assertTrue(DraftSelection.isOrphanFromDeletedPublish(leftover));
        assertEquals("dust2", chosen.id());
        assertTrue(chosen.tSpawns().isEmpty());
        assertTrue(chosen.basedOnFingerprint().isBlank());
    }

    private static RoomDraft published(String id, double tX) {
        RoomDraft draft = new RoomDraft(id, "world");
        draft.bounds(new RoomDraft.Point("world", -100, 0, -100, 0f, 0f),
                new RoomDraft.Point("world", 100, 128, 100, 0f, 0f));
        draft.addTSpawn(new RoomDraft.Point("world", tX, 64, 0, 0f, 0f));
        draft.addCtSpawn(new RoomDraft.Point("world", 80, 64, 0, 0f, 0f));
        draft.basedOnFingerprint(draft.geometryFingerprint());
        return draft;
    }
}
