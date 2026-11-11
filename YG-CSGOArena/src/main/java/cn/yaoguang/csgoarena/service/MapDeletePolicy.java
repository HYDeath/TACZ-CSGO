package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomState;

/** Published maps can be deleted unless a match is already running on them. */
public final class MapDeletePolicy {
    private MapDeletePolicy() {}

    public static boolean blocksDelete(RoomState state) {
        return state == RoomState.STARTING || state == RoomState.LIVE || state == RoomState.ROUND_END;
    }
}
