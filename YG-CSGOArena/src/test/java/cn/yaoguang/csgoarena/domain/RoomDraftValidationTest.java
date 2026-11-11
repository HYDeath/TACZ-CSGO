package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RoomDraftValidationTest {

    private static RoomDraft.Point p(double x, double y, double z) {
        return new RoomDraft.Point("world", x, y, z, 0f, 0f);
    }

    /** A fully valid draft; individual tests break one aspect at a time. */
    private static RoomDraft completeDraft() {
        RoomDraft draft = new RoomDraft("dust2", "world");
        draft.limits(2, 4).targetWins(8).timings(15, 115, 40);
        draft.bounds(p(-100, 0, -100), p(100, 128, 100));
        draft.setLobby(p(0, 64, 0));
        draft.setSpectator(p(0, 80, 0));
        draft.setSiteA(p(50, 64, 50));
        draft.setSiteB(p(-50, 64, -50));
        draft.setBombReset(p(0, 64, 10));
        draft.addTSpawn(p(-80, 64, 0)).addTSpawn(p(-80, 64, 5));
        draft.addCtSpawn(p(80, 64, 0)).addCtSpawn(p(80, 64, 5));
        draft.buyzones(new RoomDraft.Zone(p(-80, 64, 2), 8), new RoomDraft.Zone(p(80, 64, 2), 8));
        return draft;
    }

    @Test
    void completeDraftValidates() {
        assertEquals(List.of(), completeDraft().validate());
    }

    @Test
    void missingBombResetIsRejected() {
        RoomDraft draft = completeDraft();
        draft.setBombReset(null);
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("炸弹重置点")));
    }

    @Test
    void missingBoundsIsRejected() {
        RoomDraft draft = completeDraft();
        draft.bounds(null, null);
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("边界")));
    }

    @Test
    void lobbyIsNotRequired() {
        RoomDraft draft = completeDraft();
        draft.setLobby(null);
        assertEquals(List.of(), draft.validate());
    }

    @Test
    void pointOutsideBoundsIsRejectedNotClamped() {
        RoomDraft draft = completeDraft();
        draft.clearTSpawns();
        draft.addTSpawn(p(999, 64, 0));
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("T 出生点") && e.contains("边界之外")));
    }

    @Test
    void pointInWrongWorldIsRejected() {
        RoomDraft draft = completeDraft();
        draft.setSpectator(new RoomDraft.Point("nether", 0, 80, 0, 0f, 0f));
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("SPECTATOR") && e.contains("绑定世界")));
    }

    @Test
    void overlappingBombSitesAreRejected() {
        RoomDraft draft = completeDraft();
        draft.setSiteB(p(52, 64, 52));
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("距离过近")));
    }

    @Test
    void illegalTimingsAreRejected() {
        RoomDraft draft = completeDraft();
        draft.timings(0, 115, 40);
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("冻结时间")));
        draft.timings(15, 5, 40);
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("回合时间")));
        draft.timings(15, 115, 1000);
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("C4 时间")));
    }

    @Test
    void missingSpawnsAreRejected() {
        RoomDraft draft = completeDraft();
        draft.clearTSpawns();
        assertTrue(draft.validate().stream().anyMatch(e -> e.contains("T 出生点")));
    }

    @Test
    void applyPointFillsCompanionDefaults() {
        RoomDraft draft = new RoomDraft("mirage", "world");
        RoomDraft.Point spawn = p(-80, 64, 0);
        assertNull(draft.applyPoint("T_SPAWN", spawn));
        assertEquals(1, draft.tSpawns().size());
        assertNotNull(draft.tBuyzone());
        assertNull(draft.applyPoint("A", p(40, 64, 40)));
        assertNotNull(draft.bombReset());
        assertNull(draft.applyPoint("BOUNDS_1", p(-10, 0, -10)));
        assertNull(draft.applyPoint("BOUNDS_2", p(10, 80, 10)));
        assertTrue(draft.boundsMin().x() <= draft.boundsMax().x());
        assertTrue(draft.checklist().contains("T×1"));
        assertEquals("未知点位: FOO", draft.applyPoint("FOO", spawn));
    }

    @Test
    void firstSpawnCaptureAfterHydrateReplacesOldList() {
        RoomDraft draft = completeDraft();
        assertEquals(2, draft.tSpawns().size());
        draft.markReplaceSpawnsOnNextCapture();
        assertNull(draft.applyPoint("T_SPAWN", p(-12, 64, 4)));
        assertEquals(1, draft.tSpawns().size());
        assertEquals(-12.0, draft.tSpawns().get(0).x());
        assertNull(draft.applyPoint("T_SPAWN", p(-20, 64, 8)));
        assertEquals(2, draft.tSpawns().size());
        draft.markReplaceSpawnsOnNextCapture();
        assertNull(draft.applyPoint("CT_SPAWN", p(12, 64, 4)));
        assertEquals(1, draft.ctSpawns().size());
        assertEquals(12.0, draft.ctSpawns().get(0).x());
    }

    @Test
    void buyzoneFollowsEveryTeamSpawn() {
        RoomDraft draft = completeDraft();
        String spec = draft.tBuyzoneSpec();
        assertTrue(spec.startsWith("world:"));
        assertTrue(spec.contains("-80.0"));
        draft.addTSpawn(p(-70, 64, 12));
        String multi = draft.tBuyzoneSpec();
        assertTrue(multi.split(":").length >= 9);
        assertTrue(multi.contains("12.0"));
    }
}
