package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MatchCallsTest {
    @Test
    void aBreakRunsOut() {
        MatchCalls calls = new MatchCalls();
        assertEquals(MatchCalls.Break.NONE, calls.now());
        assertEquals(0, calls.secondsLeft());
        calls.begin(MatchCalls.Break.HALF_TIME, 15_000_000_000L);
        assertEquals(15, calls.secondsLeft());
        assertFalse(calls.warmedUp());
        calls.begin(MatchCalls.Break.HALF_TIME, 0L);
        assertEquals(0, calls.secondsLeft());
        calls.end();
        assertEquals(MatchCalls.Break.NONE, calls.now());
    }

    @Test
    void anAdminDoesNotTakeATimeoutAway() {
        MatchCalls calls = new MatchCalls();
        calls.beginTimeout(Team.CT, 30_000_000_000L);
        assertEquals(0L, calls.restNanos());
        calls.pause();
        assertEquals(MatchCalls.Break.NONE, calls.now());
        assertEquals(Team.CT, calls.timeoutOf());
        assertTrue(calls.restNanos() > 25_000_000_000L);
        calls.pause();
        assertTrue(calls.restNanos() > 25_000_000_000L, "stopping it twice loses nothing");
        calls.beginTimeout(calls.timeoutOf(), calls.restNanos());
        assertTrue(calls.secondsLeft() > 25);
        calls.end();
        calls.pause();
        assertEquals(0L, calls.restNanos(), "it had run out");
    }

    @Test
    void callingAgainHasToWait() {
        long second = 1_000_000_000L;
        UUID caller = UUID.randomUUID();
        UUID mate = UUID.randomUUID();
        MatchCalls calls = new MatchCalls();
        assertEquals(0, calls.waits(Team.T, caller, TeamVote.Issue.TIMEOUT, 0L));
        calls.open(Team.T, new TeamVote(TeamVote.Issue.TIMEOUT, caller, List.of(caller, mate), 0L), 0L);
        assertNotNull(calls.vote(Team.T));
        assertNull(calls.vote(Team.CT));
        calls.close(Team.T, TeamVote.Result.PASSED, second);
        assertNull(calls.vote(Team.T));
        assertEquals(110, calls.waits(Team.T, caller, TeamVote.Issue.TIMEOUT, 10 * second));
        assertEquals(0, calls.waits(Team.T, mate, TeamVote.Issue.TIMEOUT, 10 * second), "somebody else may call at once");
        calls.open(Team.T, new TeamVote(TeamVote.Issue.TIMEOUT, mate, List.of(caller, mate), 10 * second), 10 * second);
        calls.close(Team.T, TeamVote.Result.FAILED, 25 * second);
        assertEquals(300, calls.waits(Team.T, caller, TeamVote.Issue.TIMEOUT, 25 * second), "the team has said no");
        assertEquals(0, calls.waits(Team.T, caller, TeamVote.Issue.TIMEOUT, 325 * second));
        assertEquals(0, calls.waits(Team.CT, UUID.randomUUID(), TeamVote.Issue.TIMEOUT, 26 * second));
    }

    @Test
    void thereIsOneWarmup() {
        MatchCalls calls = new MatchCalls();
        calls.begin(MatchCalls.Break.WARMUP, 15_000_000_000L);
        calls.end();
        assertTrue(calls.warmedUp());
    }
}
