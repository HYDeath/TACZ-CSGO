package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;

/**
 * Copies published map geometry onto a player room without changing room rules, except the two that belong to the map.
 */
public final class PublishedMapRefresh {
    private PublishedMapRefresh() {}

    public static boolean canRefresh(RoomState state) {
        return state == RoomState.LOBBY || state == RoomState.CREATED;
    }

    public static RoomDefinition overlayGeometry(RoomDefinition room, RoomDefinition published) {
        return new RoomDefinition(
                room.id(), room.displayName(), room.mapTemplateId(),
                room.minPlayers(), room.maxPlayers(), room.rules().withRoom(room.rules().room().ofMap(published.rules().room())),
                room.gameMode(), room.allowMidJoin(), room.allowSpectate(),
                room.stakeAmount(), room.officialRewardFallback(),
                published.boundsSpec(), published.tBuyzoneSpec(), published.ctBuyzoneSpec());
    }
}
