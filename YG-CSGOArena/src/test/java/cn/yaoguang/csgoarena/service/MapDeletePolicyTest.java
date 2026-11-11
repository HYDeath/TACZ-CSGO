package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MapDeletePolicyTest {

    @Test
    void runningMatchesBlockMapDelete() {
        assertTrue(MapDeletePolicy.blocksDelete(RoomState.STARTING));
        assertTrue(MapDeletePolicy.blocksDelete(RoomState.LIVE));
        assertTrue(MapDeletePolicy.blocksDelete(RoomState.ROUND_END));
        assertFalse(MapDeletePolicy.blocksDelete(RoomState.LOBBY));
        assertFalse(MapDeletePolicy.blocksDelete(RoomState.CREATED));
    }
}
