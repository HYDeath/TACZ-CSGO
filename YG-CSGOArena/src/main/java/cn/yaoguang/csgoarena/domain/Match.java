package cn.yaoguang.csgoarena.domain;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class Match {
    private final String id;
    private final UUID roomId;
    private final MatchRules rules;
    private final Set<String> submittedRoundIds = new HashSet<>();
    private MatchState state = MatchState.CREATED;
    private MatchPhase phase = MatchPhase.REGULATION;
    private Round currentRound;
    private int tScore;
    private int ctScore;
    private Team tSideTeam = Team.T;
    private int overtimeIndex;
    private int overtimeRoundInBlock;
    private int overtimeTScore;
    private int overtimeCtScore;
    private long revision;

    public Match(String id, UUID roomId, MatchRules rules) {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        this.id = id;
        this.roomId = Objects.requireNonNull(roomId, "roomId");
        this.rules = Objects.requireNonNull(rules, "rules");
    }

    public String id() { return id; }
    public UUID roomId() { return roomId; }
    public MatchRules rules() { return rules; }
    public MatchState state() { return state; }
    public MatchPhase phase() { return phase; }
    /** Rounds won by the original T identity. HUD must use {@link #sideScore(Team)}. */
    public int tScore() { return tScore; }
    /** Rounds won by the original CT identity. HUD must use {@link #sideScore(Team)}. */
    public int ctScore() { return ctScore; }

    /**
     * Rounds won by whoever is currently playing {@code side} (live T or CT).
     * After a half-time swap the numbers follow the players onto the new colour.
     */
    public int sideScore(Team side) {
        Team stable = stableTeamOnSide(side);
        if (stable == Team.T) return tScore;
        if (stable == Team.CT) return ctScore;
        return 0;
    }
    public Team stableTeamOnSide(Team side) {
        if (side == Team.SPECTATOR) return Team.SPECTATOR;
        return side == Team.T ? tSideTeam : opposite(tSideTeam);
    }
    public Team sideForStableTeam(Team stableTeam) {
        if (stableTeam == Team.SPECTATOR) return Team.SPECTATOR;
        return stableTeam == tSideTeam ? Team.T : Team.CT;
    }
    public void swapSides() {
        if (state == MatchState.FINISHED || state == MatchState.CANCELLED) throw new IllegalStateException("match is terminal");
        tSideTeam = opposite(tSideTeam);
        revision++;
    }
    /**
     * First-to-N for the HUD: regulation target, then +3 per MR3 overtime block
     * (13 → 16 → 19 …).
     */
    public int effectiveWinTarget() {
        int base = rules.regulationTargetWins();
        if (phase == MatchPhase.OVERTIME || overtimeIndex > 0) {
            return base + Math.max(1, overtimeIndex) * 3;
        }
        return base;
    }

    public int overtimeIndex() { return overtimeIndex; }
    public int overtimeRoundInBlock() { return overtimeRoundInBlock; }
    public int overtimeTScore() { return overtimeTScore; }
    public int overtimeCtScore() { return overtimeCtScore; }
    public long revision() { return revision; }
    public Optional<Round> currentRound() { return Optional.ofNullable(currentRound); }

    public boolean sidesSwappedInOvertime() {
        return phase == MatchPhase.OVERTIME && overtimeRoundInBlock >= 3;
    }

    public int completedRounds() { return submittedRoundIds.size(); }

    public boolean canStartNextRound() {
        if (state == MatchState.FINISHED || state == MatchState.CANCELLED) return false;
        return currentRound == null || currentRound.phase() == RoundPhase.ENDED;
    }

    public Round startNextRound(String roundId) {
        if (!canStartNextRound()) {
            throw new IllegalStateException(state == MatchState.FINISHED || state == MatchState.CANCELLED
                    ? "match is terminal" : "current round has not ended");
        }
        int number = currentRound == null ? 1 : currentRound.number() + 1;
        currentRound = new Round(roundId, number);
        state = MatchState.RUNNING;
        revision++;
        return currentRound;
    }

    /** Returns false when a duplicate round callback was already committed. */
    public boolean recordCurrentRound() {
        if (state != MatchState.RUNNING || currentRound == null
                || currentRound.phase() != RoundPhase.ENDED) {
            throw new IllegalStateException("no completed current round");
        }
        if (!submittedRoundIds.add(currentRound.id())) return false;

        Team winner = stableTeamOnSide(currentRound.winner().orElseThrow());
        if (phase == MatchPhase.REGULATION) {
            if (winner == Team.T) tScore++;
            else if (winner == Team.CT) ctScore++;
            else throw new IllegalStateException("invalid round winner");
            evaluateRegulation();
        } else if (phase == MatchPhase.OVERTIME) {
            overtimeRoundInBlock++;
            if (winner == Team.T) overtimeTScore++;
            else if (winner == Team.CT) overtimeCtScore++;
            else throw new IllegalStateException("invalid round winner");
            evaluateOvertime();
        } else {
            throw new IllegalStateException("match phase is terminal");
        }
        revision++;
        return true;
    }

    private void evaluateRegulation() {
        int target = rules.regulationTargetWins();
        int tieScore = target - 1;
        if (tScore == tieScore && ctScore == tieScore) {
            phase = MatchPhase.OVERTIME;
            overtimeIndex = 1;
            return;
        }
        if (tScore >= target || ctScore >= target) finish();
    }

    private void evaluateOvertime() {
        if (overtimeTScore >= 4 || overtimeCtScore >= 4) {
            finish();
            return;
        }
        if (overtimeRoundInBlock == 6) {
            if (overtimeTScore != 3 || overtimeCtScore != 3) {
                throw new IllegalStateException("invalid completed MR3 block");
            }
            overtimeIndex++;
            overtimeRoundInBlock = 0;
            overtimeTScore = 0;
            overtimeCtScore = 0;
        }
    }

    private static Team opposite(Team team) {
        return team == Team.T ? Team.CT : Team.T;
    }

    private void finish() {
        state = MatchState.FINISHED;
        phase = MatchPhase.FINISHED;
    }

    public void cancel() {
        if (state == MatchState.FINISHED || state == MatchState.CANCELLED) {
            throw new IllegalStateException("match is terminal");
        }
        state = MatchState.CANCELLED;
        revision++;
    }
}
