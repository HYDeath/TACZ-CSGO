package cn.yaoguang.csgoarena.domain;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One question to one team. Changed on the global thread only. */
public final class TeamVote {
    public enum Issue { TIMEOUT, SURRENDER, KICK }
    public enum Result { OPEN, PASSED, FAILED }

    /** sv_vote_timer_duration. */
    private static final long NANOS = 15_000_000_000L;
    /** sv_vote_quorum_ratio. */
    private static final double QUORUM = 0.501;

    private final Issue issue;
    private final UUID caller;
    /** Whom the team would put out, null for the other questions. */
    private final UUID target;
    private final long endsAt;
    private final Set<UUID> voters;
    private final Map<UUID, Boolean> cast = new HashMap<>();

    public TeamVote(Issue issue, UUID caller, Collection<UUID> voters, long now) { this(issue, caller, null, voters, now); }

    /** Whoever asks is for it. Who is to go is not asked. */
    public TeamVote(Issue issue, UUID caller, UUID target, Collection<UUID> voters, long now) {
        this.issue = issue;
        this.caller = caller;
        this.target = target;
        this.voters = new HashSet<>(voters);
        this.voters.add(caller);
        this.voters.remove(target);
        this.endsAt = now + NANOS;
        cast.put(caller, true);
    }

    public Issue issue() { return issue; }
    public UUID caller() { return caller; }
    public UUID target() { return target; }

    /** @return false for somebody who has no vote or has given it already */
    public boolean cast(UUID voter, boolean yes) { return voters.contains(voter) && cast.putIfAbsent(voter, yes) == null; }

    /** Only who is still there counts. */
    public void keep(Collection<UUID> present) {
        voters.retainAll(present);
        cast.keySet().retainAll(present);
    }

    public int yes() { return (int) cast.values().stream().filter(yes -> yes).count(); }

    public int needed() { return Math.max(1, (int) Math.ceil(voters.size() * QUORUM)); }

    /** 0 not voted yet, 1 yes, 2 no. */
    public int own(UUID voter) {
        Boolean yes = cast.get(voter);
        return yes == null ? 0 : yes ? 1 : 2;
    }

    public int secondsLeft(long now) { return (int) Math.max(0L, (endsAt - now + 999_999_999L) / 1_000_000_000L); }

    public Result result(long now) {
        if (voters.isEmpty()) return Result.FAILED;
        if (yes() >= needed()) return Result.PASSED;
        int open = voters.size() - cast.size();
        return now - endsAt >= 0L || yes() + open < needed() ? Result.FAILED : Result.OPEN;
    }
}
