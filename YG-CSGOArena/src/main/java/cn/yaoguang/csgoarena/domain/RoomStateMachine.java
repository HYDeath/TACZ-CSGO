package cn.yaoguang.csgoarena.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public final class RoomStateMachine {
    private static final Map<RoomState, Set<RoomState>> ALLOWED = Map.of(
            RoomState.CREATED, EnumSet.of(RoomState.LOBBY, RoomState.CLOSED),
            RoomState.LOBBY, EnumSet.of(RoomState.STARTING, RoomState.CLOSED),
            RoomState.STARTING, EnumSet.of(RoomState.LIVE, RoomState.LOBBY, RoomState.CLOSED),
            RoomState.LIVE, EnumSet.of(RoomState.ROUND_END, RoomState.FINISHED, RoomState.CLOSED),
            RoomState.ROUND_END, EnumSet.of(RoomState.LIVE, RoomState.FINISHED, RoomState.CLOSED),
            RoomState.FINISHED, EnumSet.of(RoomState.CLOSED),
            RoomState.CLOSED, EnumSet.noneOf(RoomState.class));

    private RoomState state = RoomState.CREATED;
    public RoomState state() { return state; }

    public void transitionTo(RoomState next) {
        if (!ALLOWED.get(state).contains(next)) {
            throw new IllegalStateException("Illegal room transition " + state + " -> " + next);
        }
        state = next;
    }
}
