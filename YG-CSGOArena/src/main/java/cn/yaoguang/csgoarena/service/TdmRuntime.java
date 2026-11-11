package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.TdmMatch;
import cn.yaoguang.csgoarena.domain.Team;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/** Runtime boundary that emits match completion exactly once. */
public final class TdmRuntime {
    private final TdmMatch match;
    private final Consumer<Team> terminalHandler;
    private final long generation;
    private boolean terminalEmitted;

    public TdmRuntime(TdmMatch match, Consumer<Team> terminalHandler) {
        this(match, terminalHandler, 0L);
    }

    public TdmRuntime(TdmMatch match, Consumer<Team> terminalHandler, long generation) {
        this.match = Objects.requireNonNull(match, "match");
        this.terminalHandler = Objects.requireNonNull(terminalHandler, "terminalHandler");
        this.generation = generation;
    }

    public TdmMatch match() { return match; }

    /** Monotonic id distinguishing this match instance from earlier ones in the same room. */
    public long generation() { return generation; }

    public boolean onDeath(String eventId, UUID killer, UUID victim) {
        boolean recorded = match.recordDeath(eventId, killer, victim);
        if (recorded && match.terminal() && !terminalEmitted) {
            terminalEmitted = true;
            terminalHandler.accept(match.winner());
        }
        return recorded;
    }

    public boolean terminalEmitted() { return terminalEmitted; }
}
