package cn.yaoguang.csgoarena.domain;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** What stands between the rounds of a match, and what its teams have called for. Changed on the global thread only. */
public final class MatchCalls {
    /** In the order of the wire. In the half-time the sides change, before an overtime they stay. */
    public enum Break { NONE, WARMUP, HALF_TIME, TIMEOUT, OVERTIME }

    /** sv_vote_creation_timer: how long one player waits after a call of theirs. */
    private static final long CALLER_NANOS = 120_000_000_000L;
    /** sv_vote_failure_timer: how long a team waits after it has said no. */
    private static final long REFUSED_NANOS = 300_000_000_000L;

    private volatile Break now = Break.NONE;
    private volatile long endsAt;
    private volatile boolean warmedUp;
    private Team timeoutOf;
    /** What was left of a timeout when an admin stopped the match. */
    private long restNanos;
    private TeamTimeouts timeouts;
    private final Map<Team, TeamVote> votes = new EnumMap<>(Team.class);
    private final Map<UUID, Long> lastCalls = new HashMap<>();
    private final Map<Team, Map<TeamVote.Issue, Long>> refused = new EnumMap<>(Team.class);

    public Break now() { return now; }

    public void begin(Break what, long nanos) {
        if (what == Break.WARMUP) warmedUp = true;
        now = what;
        endsAt = System.nanoTime() + nanos;
    }

    public void end() { now = Break.NONE; }

    /** A match has one warm-up, also when it was cut short. */
    public boolean warmedUp() { return warmedUp; }

    public long nanosLeft() { return now == Break.NONE ? 0L : Math.max(0L, endsAt - System.nanoTime()); }

    public int secondsLeft() { return (int) ((nanosLeft() + 999_999_999L) / 1_000_000_000L); }

    // ── Timeouts ──

    public TeamTimeouts timeouts(MatchRules rules) {
        if (timeouts == null) timeouts = new TeamTimeouts(rules.value(RoomRule.TIMEOUTS));
        return timeouts;
    }

    /** The original team whose timeout runs or was stopped, or null. */
    public Team timeoutOf() { return timeoutOf; }

    public void beginTimeout(Team stable, long nanos) {
        timeoutOf = stable;
        restNanos = 0L;
        begin(Break.TIMEOUT, nanos);
    }

    /** An admin stops the match: a timeout goes on when he lets it. */
    public void pause() {
        if (now == Break.TIMEOUT) restNanos = nanosLeft(); // else what an earlier stop has left
        votes.clear();
        end();
    }

    /** What is left of the timeout that an admin has stopped, 0 when there is none. */
    public long restNanos() { return restNanos; }

    // ── Votes ──

    public TeamVote vote(Team stable) { return votes.get(stable); }

    /** For how many seconds this player may not call for a vote, or the team not for this one. */
    public int waits(Team stable, UUID caller, TeamVote.Issue issue, long now) {
        Long last = lastCalls.get(caller);
        Long no = refused.getOrDefault(stable, Map.of()).get(issue);
        long left = Math.max(last == null ? 0L : CALLER_NANOS - (now - last), no == null ? 0L : REFUSED_NANOS - (now - no));
        return left <= 0L ? 0 : (int) ((left + 999_999_999L) / 1_000_000_000L);
    }

    public TeamVote open(Team stable, TeamVote vote, long now) {
        lastCalls.put(vote.caller(), now);
        votes.put(stable, vote);
        return vote;
    }

    public void close(Team stable, TeamVote.Result result, long now) {
        TeamVote vote = votes.remove(stable);
        if (vote != null && result == TeamVote.Result.FAILED) refused.computeIfAbsent(stable, team -> new EnumMap<>(TeamVote.Issue.class)).put(vote.issue(), now);
    }
}
