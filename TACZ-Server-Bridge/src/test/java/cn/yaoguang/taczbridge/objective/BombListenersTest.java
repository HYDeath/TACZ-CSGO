package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BombListenersTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @Test
    void whoLeavesIsNamedOnce() {
        BombListeners listeners = new BombListeners();
        assertEquals(List.of(), listeners.leftSince(Set.of(A, B)));
        assertEquals(List.of(B), listeners.leftSince(Set.of(A)));
        assertEquals(List.of(), listeners.leftSince(Set.of(A)));
    }

    @Test
    void whoComesLaterOrComesBackLeavesLikeEverybodyElse() {
        BombListeners listeners = new BombListeners();
        listeners.leftSince(Set.of(A));
        assertEquals(List.of(), listeners.leftSince(Set.of(A, B)));
        assertEquals(List.of(B), listeners.leftSince(Set.of(A)));
        assertEquals(List.of(), listeners.leftSince(Set.of(A, B)));
        assertEquals(List.of(B), listeners.leftSince(Set.of(A)));
    }

    @Test
    void aRoomThatIsGoneHasNobody() {
        BombListeners listeners = new BombListeners();
        listeners.leftSince(Set.of(A, B));
        assertEquals(Set.of(A, B), Set.copyOf(listeners.leftSince(Set.of())));
        assertEquals(List.of(), listeners.leftSince(Set.of()));
    }
}
