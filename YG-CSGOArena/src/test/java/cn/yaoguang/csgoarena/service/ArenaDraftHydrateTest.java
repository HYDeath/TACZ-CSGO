package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomDraft;
import cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ArenaDraftHydrateTest {

    @Test
    void publishedTemplateReloadsIntoDraft() {
        RoomDefinition definition = new RoomDefinition("dust2", "Dust II", "dust2", 2, 10, 8,
                RoomDefinition.GameMode.DEFUSAL, true, true, 0L,
                "world:-100:0:-100:100:128:100", "world:-80:64:2:8", "world:80:64:2:8");
        List<SqlRoomTemplateRepository.PointRecord> points = List.of(
                point("LOBBY", 0, 64, 0),
                point("T_SPAWN_1", -80, 64, 0),
                point("CT_SPAWN_1", 80, 64, 0),
                point("A", 50, 64, 50));
        RoomDraft draft = ArenaDraftService.hydrate(definition, points, "world");
        assertEquals("Dust II", draft.displayName());
        assertEquals(1, draft.tSpawns().size());
        assertEquals(1, draft.ctSpawns().size());
        assertNotNull(draft.lobby());
        assertNotNull(draft.siteA());
        assertNotNull(draft.boundsMin());
        assertNotNull(draft.tBuyzone());
        assertNull(draft.applyPoint("T_SPAWN", new RoomDraft.Point("world", -12, 64, 4, 0f, 0f)));
        assertEquals(1, draft.tSpawns().size());
        assertEquals(-12.0, draft.tSpawns().get(0).x());
    }

    private static SqlRoomTemplateRepository.PointRecord point(String name, double x, double y, double z) {
        return new SqlRoomTemplateRepository.PointRecord("dust2", name, "world", x, y, z, 0f, 0f, 0);
    }
}
