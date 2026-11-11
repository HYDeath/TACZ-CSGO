package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishedMapRefreshTest {

    @Test
    void lobbyAndCreatedRefreshLiveDoesNot() {
        assertTrue(PublishedMapRefresh.canRefresh(RoomState.LOBBY));
        assertTrue(PublishedMapRefresh.canRefresh(RoomState.CREATED));
        assertFalse(PublishedMapRefresh.canRefresh(RoomState.LIVE));
        assertFalse(PublishedMapRefresh.canRefresh(RoomState.STARTING));
        assertFalse(PublishedMapRefresh.canRefresh(RoomState.ROUND_END));
    }

    @Test
    void overlayKeepsRoomRulesAndTakesPublishedBounds() {
        RoomDefinition room = new RoomDefinition("room-1", "房间", "dust2", 2, 10, 8,
                RoomDefinition.GameMode.DEFUSAL, false, true, 500L,
                "world:0:0:0:1:1:1", "old-t", "old-ct");
        RoomDefinition published = new RoomDefinition("dust2", "Dust II", "dust2", 2, 10, 8,
                RoomDefinition.GameMode.DEFUSAL, true, true, 0L,
                "world:-100:0:-100:100:128:100", "world:-80:64:2:8", "world:80:64:2:8");
        RoomDefinition next = PublishedMapRefresh.overlayGeometry(room, published);
        assertEquals("room-1", next.id());
        assertEquals(500L, next.stakeAmount());
        assertFalse(next.allowMidJoin());
        assertEquals("world:-100:0:-100:100:128:100", next.boundsSpec());
        assertEquals("world:-80:64:2:8", next.tBuyzoneSpec());
    }
}
