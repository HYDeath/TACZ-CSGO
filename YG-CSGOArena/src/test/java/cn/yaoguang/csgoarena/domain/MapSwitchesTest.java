package cn.yaoguang.csgoarena.domain;

import cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode;
import cn.yaoguang.csgoarena.service.PublishedMapRefresh;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an admin says about a map holds in every room on it, whatever the room has set. */
class MapSwitchesTest {
    private static RoomDefinition room(String id, GameMode mode) {
        return new RoomDefinition(id, id, "map", 2, 10, mode == GameMode.DEFUSAL ? 13 : 100, mode, true, true, 0L, "", "", "");
    }

    @Test
    void bothAreOffUnlessAnAdminTurnsThemOn() {
        for (GameMode mode : GameMode.values()) {
            assertFalse(room("a", mode).rules().on(RoomRule.BARRIERS));
            assertFalse(room("a", mode).rules().on(RoomRule.DOORS));
        }
        assertTrue(RoomRule.BARRIERS.ofMap() && RoomRule.DOORS.ofMap());
        assertFalse(RoomRule.RADAR.ofMap());
    }

    @Test
    void aRoomTakesThemFromItsMapBeforeTheMatchAndKeepsItsOwnRules() {
        RoomDefinition map = room("map", GameMode.DEFUSAL);
        map = map.withRules(map.rules().withRoom(RoomRules.CS2.with(RoomRule.DOORS, 1).with(RoomRule.FREEZE_TIME, 5)));
        RoomDefinition room = room("room", GameMode.TEAM_DEATHMATCH);
        room = room.withRules(room.rules().withRoom(RoomRules.CS2.with(RoomRule.BARRIERS, 1).with(RoomRule.FREEZE_TIME, 9)));
        RoomDefinition fresh = PublishedMapRefresh.overlayGeometry(room, map);
        assertTrue(fresh.rules().on(RoomRule.DOORS));
        assertFalse(fresh.rules().on(RoomRule.BARRIERS), "the map does not say so");
        assertEquals(9, fresh.rules().value(RoomRule.FREEZE_TIME));
        assertEquals(GameMode.TEAM_DEATHMATCH, fresh.gameMode());
    }

    @Test
    void theyAreStoredWithTheOtherRules() {
        RoomRules set = RoomRules.CS2.with(RoomRule.DOORS, 1);
        assertEquals("doors=1", set.encode());
        assertEquals(set, RoomRules.decode("doors=1"));
        assertEquals(RoomRules.CS2.with(RoomRule.RADAR, 0).with(RoomRule.DOORS, 1), RoomRules.CS2.with(RoomRule.RADAR, 0).ofMap(set));
    }
}
