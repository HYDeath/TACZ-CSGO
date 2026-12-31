package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdleWatchTest {
    private final IdleWatch watch = new IdleWatch();
    private final UUID player = UUID.randomUUID();

    private int round(boolean plays) {
        watch.roundLive(List.of(player));
        if (plays) watch.touch(player);
        return watch.roundOver(player);
    }

    @Test
    void onlyRoundsInARowCount() {
        assertEquals(1, round(false));
        assertEquals(2, round(false));
        assertEquals(0, round(true));
        assertEquals(1, round(false));
    }

    @Test
    void whoComesBackBetweenTwoRoundsIsNotIdle() {
        assertEquals(1, round(false));
        watch.touch(player); // in the freeze time
        assertEquals(1, round(false), "that round counts from one again");
    }

    @Test
    void idleOnlyFromTheMomentTheRoundIsLive() {
        assertFalse(watch.idle(player), "somebody outside of a match");
        watch.touch(player);
        watch.roundLive(List.of(player));
        assertTrue(watch.idle(player));
        watch.touch(player);
        assertFalse(watch.idle(player));
        watch.forget(player);
        assertEquals(0, watch.roundOver(player));
    }

    @Test
    void theRuleIsOffByDefaultAndThenTakesOutWhoReachesIt() {
        UUID other = UUID.randomUUID();
        Map<UUID, Integer> rounds = Map.of(player, 3, other, 1);
        assertEquals(List.of(), IdleWatch.tooLong(rounds, 0));
        assertEquals(List.of(player), IdleWatch.tooLong(rounds, 2));
        assertEquals(List.of(player), IdleWatch.tooLong(rounds, 3));
        assertEquals(List.of(), IdleWatch.tooLong(rounds, 4));
    }
}
