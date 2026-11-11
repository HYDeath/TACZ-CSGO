package cn.yaoguang.csgoarena.domain;

import java.util.Objects;
import java.util.Optional;

public final class Round {
    private final String id;
    private final int number;
    private RoundPhase phase = RoundPhase.FREEZE;
    private Team winner;
    private RoundEndReason endReason;
    private BombObjective bomb;

    public Round(String id, int number) {
        this.id = requireId(id, "id");
        if (number < 1) throw new IllegalArgumentException("round number must be positive");
        this.number = number;
    }

    public String id() { return id; }
    public int number() { return number; }
    public RoundPhase phase() { return phase; }
    public Optional<Team> winner() { return Optional.ofNullable(winner); }
    public Optional<RoundEndReason> endReason() { return Optional.ofNullable(endReason); }
    public Optional<BombObjective> bomb() { return Optional.ofNullable(bomb); }
    public void setBomb(BombObjective bomb) {
        if (phase != RoundPhase.FREEZE || this.bomb != null) throw new IllegalStateException("bomb already initialized");
        this.bomb = Objects.requireNonNull(bomb, "bomb");
    }

    public void startLive() {
        if (phase != RoundPhase.FREEZE) throw new IllegalStateException("round is not frozen");
        phase = RoundPhase.LIVE;
    }

    public void end(Team winner, RoundEndReason reason) {
        if (phase != RoundPhase.LIVE) throw new IllegalStateException("only a live round can end");
        if (winner == Team.SPECTATOR) throw new IllegalArgumentException("spectator cannot win a round");
        this.winner = Objects.requireNonNull(winner, "winner");
        this.endReason = Objects.requireNonNull(reason, "reason");
        phase = RoundPhase.ENDED;
    }

    public void abort() {
        if (phase == RoundPhase.ENDED) return;
        winner = null;
        endReason = RoundEndReason.ADMIN;
        phase = RoundPhase.ENDED;
    }

    private static String requireId(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) throw new IllegalArgumentException(name + " must not be blank");
        return value;
    }
}
