package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TeamTimeoutsTest {
    @Test
    void oneAfterTheOther() {
        TeamTimeouts timeouts = new TeamTimeouts(1);
        assertNull(timeouts.begin());
        assertTrue(timeouts.call(Team.CT));
        assertFalse(timeouts.call(Team.T), "another one waits");
        assertEquals(Team.CT, timeouts.called());
        assertEquals(Team.CT, timeouts.begin());
        assertTrue(timeouts.call(Team.T), "it runs, so the next one may wait");
        assertEquals(Team.T, timeouts.begin());
        assertFalse(timeouts.call(Team.CT), "none left");
        assertEquals(0, timeouts.left(Team.T) + timeouts.left(Team.CT));
        assertFalse(new TeamTimeouts(3).call(Team.SPECTATOR));
    }

    @Test
    void everyOvertimeHasOne() {
        TeamTimeouts timeouts = new TeamTimeouts(3);
        timeouts.call(Team.T);
        timeouts.begin();
        timeouts.overtime(0);
        assertEquals(2, timeouts.left(Team.T));
        timeouts.overtime(1);
        assertEquals(1, timeouts.left(Team.T));
        assertEquals(1, timeouts.left(Team.CT));
        assertTrue(timeouts.call(Team.T));
        timeouts.overtime(1);
        assertEquals(0, timeouts.left(Team.T), "the same overtime gives none again");
        timeouts.overtime(2);
        assertEquals(1, timeouts.left(Team.T));
    }

    @Test
    void aRoomWithoutTimeoutsHasNoneInTheOvertimeEither() {
        TeamTimeouts timeouts = new TeamTimeouts(0);
        timeouts.overtime(1);
        assertFalse(timeouts.call(Team.T));
    }
}
