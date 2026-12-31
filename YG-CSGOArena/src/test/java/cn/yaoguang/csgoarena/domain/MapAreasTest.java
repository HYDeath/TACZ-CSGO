package cn.yaoguang.csgoarena.domain;

import cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MapAreasTest {
    private static RoomDefinition map(String id, String template, String bounds) {
        return new RoomDefinition(id, id, template, 2, 10, 13, GameMode.DEFUSAL, true, true, 0L, bounds, "", "");
    }

    @Test
    void everyBlockOfTheAreaBelongsToItAndTheFloorBelowTheClickedCornerToo() {
        MapAreas areas = MapAreas.of(List.of(map("a", "a", "w:-20.5:61.0:-30.5:9.5:80.0:4.5")), List.of());
        assertEquals("a", areas.at("w", -21, 60, -31), "the block that was clicked for the lower corner");
        assertEquals("a", areas.at("w", 9, 80, 4));
        assertNull(areas.at("w", -22, 60, -31));
        assertNull(areas.at("w", -21, 59, -31));
        assertNull(areas.at("w", 10, 70, 0));
        assertNull(areas.at("other", 0, 70, 0));
        assertNull(MapAreas.NONE.at("w", 0, 70, 0));
    }

    @Test
    void twoMapsBesideEachOtherAndOneWithoutAnArea() {
        MapAreas areas = MapAreas.of(List.of(map("a", "a", "w:0.5:10:0.5:9.5:20:9.5"), map("b", "b", "w:10.5:10:0.5:19.5:20:9.5"), map("c", "c", "")), List.of());
        assertEquals("a", areas.at("w", 9, 15, 5));
        assertEquals("b", areas.at("w", 10, 15, 5));
    }

    @Test
    void aMatchKeepsTheGroundItBeganOnAndAnOldRoomNothing() {
        RoomDefinition now = map("a", "a", "w:0.5:10:0.5:5.5:20:5.5");
        RoomDefinition oldRoom = map("room-1", "a", "w:100.5:10:0.5:105.5:20:5.5");
        MapAreas areas = MapAreas.of(List.of(now, oldRoom), List.of(map("room-2", "a", "w:0.5:10:0.5:30.5:20:5.5")));
        assertEquals("a", areas.at("w", 25, 15, 3));
        assertNull(areas.at("w", 102, 15, 3));
        // A map of an old file is called after its world.
        assertEquals("dust", MapAreas.of(List.of(map("dust", "world", "w:0.5:10:0.5:5.5:20:5.5")), List.of()).at("w", 1, 15, 1));
    }

    @Test
    void aCornerFarAwayCostsNothing() {
        assertEquals("a", MapAreas.of(List.of(map("a", "a", "w:0:0:0:29999999:300:29999999")), List.of()).at("w", 20_000_000, 100, 5));
    }
}
