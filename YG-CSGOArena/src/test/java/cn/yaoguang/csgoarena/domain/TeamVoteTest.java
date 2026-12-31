package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class TeamVoteTest {
    private static final long SECOND = 1_000_000_000L;
    private final List<UUID> team = IntStream.range(0, 5).mapToObj(i -> UUID.randomUUID()).toList();

    private TeamVote vote(int players) { return new TeamVote(TeamVote.Issue.TIMEOUT, team.getFirst(), team.subList(0, players), 0L); }

    @Test
    void moreThanHalfOfTheTeamDecides() {
        int[] needed = {1, 2, 2, 3, 3};
        for (int players = 1; players <= 5; players++) assertEquals(needed[players - 1], vote(players).needed(), players + " players");
        assertEquals(TeamVote.Result.PASSED, vote(1).result(0L));
        TeamVote vote = vote(5);
        assertEquals(TeamVote.Result.OPEN, vote.result(0L));
        assertTrue(vote.cast(team.get(1), true));
        assertEquals(TeamVote.Result.OPEN, vote.result(0L));
        assertTrue(vote.cast(team.get(2), true));
        assertEquals(TeamVote.Result.PASSED, vote.result(0L));
    }

    @Test
    void everybodyHasOneVote() {
        TeamVote vote = vote(5);
        assertFalse(vote.cast(team.getFirst(), true), "the caller has voted by calling");
        assertFalse(vote.cast(UUID.randomUUID(), true), "somebody of the other team");
        assertTrue(vote.cast(team.get(1), false));
        assertFalse(vote.cast(team.get(1), true));
        assertEquals(1, vote.yes());
        assertEquals(List.of(1, 2, 0), List.of(vote.own(team.get(0)), vote.own(team.get(1)), vote.own(team.get(2))));
    }

    /** Of five, four are asked and three have to agree; of three, both others. */
    @Test
    void whoIsToGoIsNotAsked() {
        TeamVote vote = new TeamVote(TeamVote.Issue.KICK, team.getFirst(), team.get(1), team, 0L);
        assertEquals(team.get(1), vote.target());
        assertFalse(vote.cast(team.get(1), false));
        assertEquals(3, vote.needed());
        assertTrue(vote.cast(team.get(2), true));
        assertEquals(TeamVote.Result.OPEN, vote.result(0L));
        assertTrue(vote.cast(team.get(3), true));
        assertEquals(TeamVote.Result.PASSED, vote.result(0L));
        assertEquals(2, new TeamVote(TeamVote.Issue.KICK, team.getFirst(), team.get(1), team.subList(0, 3), 0L).needed());
    }

    @Test
    void failsAsSoonAsItCannotPass() {
        TeamVote vote = vote(5);
        vote.cast(team.get(1), false);
        vote.cast(team.get(2), false);
        assertEquals(TeamVote.Result.OPEN, vote.result(0L));
        vote.cast(team.get(3), false);
        assertEquals(TeamVote.Result.FAILED, vote.result(0L));
    }

    @Test
    void failsWhenTheTimeIsOver() {
        TeamVote vote = vote(5);
        assertEquals(15, vote.secondsLeft(0L));
        assertEquals(1, vote.secondsLeft(14 * SECOND + 1));
        assertEquals(TeamVote.Result.OPEN, vote.result(15 * SECOND - 1));
        assertEquals(TeamVote.Result.FAILED, vote.result(15 * SECOND));
        assertEquals(0, vote.secondsLeft(16 * SECOND));
    }

    @Test
    void whoLeavesDoesNotCount() {
        TeamVote vote = vote(5);
        vote.cast(team.get(1), true);
        vote.keep(team.subList(0, 3));
        assertEquals(TeamVote.Result.PASSED, vote.result(0L));
        TeamVote gone = vote(5);
        gone.cast(team.get(1), false);
        gone.keep(team.subList(1, 5));
        assertEquals(0, gone.yes());
        gone.keep(List.of());
        assertEquals(TeamVote.Result.FAILED, gone.result(0L));
    }
}
