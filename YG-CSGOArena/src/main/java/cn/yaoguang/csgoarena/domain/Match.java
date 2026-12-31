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
    private int halfStartedAtRound = -1;
    private Team forfeitWinner;
    private volatile boolean warmup;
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
    /** Rounds won by the original T identity, overtime included. HUD must use {@link #sideScore(Team)}. */
    public int tScore() { return tScore; }
    /** Rounds won by the original CT identity, overtime included. HUD must use {@link #sideScore(Team)}. */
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
    /** The original team that won the match; empty while it runs and after a cancel. */
    public Optional<Team> winner() {
        if (state != MatchState.FINISHED) return Optional.empty();
        if (forfeitWinner != null) return Optional.of(forfeitWinner);
        if (tScore == ctScore) return Optional.empty();
        return Optional.of(tScore > ctScore ? Team.T : Team.CT);
    }

    /**
     * Starts the half that is due with the next round, once. A round that was
     * voided after the change of sides is played again on the same sides.
     */
    public HalfStart beginHalfIfDue() {
        HalfStart due = SideSwapPolicy.halfStart(phase, completedRounds(),
                rules.regulationTargetWins(), overtimeRoundInBlock, rules.on(RoomRule.HALF_TIME));
        if (due == HalfStart.NONE || halfStartedAtRound == completedRounds()) return HalfStart.NONE;
        halfStartedAtRound = completedRounds();
        if (due == HalfStart.SWAP_SIDES) swapSides();
        return due;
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

    /** Everybody fights before the first round; nothing of it counts, and there is nothing to win. */
    public Round startWarmup(String roundId) {
        if (currentRound != null || !canStartNextRound()) throw new IllegalStateException("a warm-up comes before the first round");
        currentRound = new Round(roundId, 1);
        currentRound.startLive();
        warmup = true;
        state = MatchState.RUNNING;
        revision++;
        return currentRound;
    }

    public boolean warmup() { return warmup; }

    /** The next round is the first one. */
    public void endWarmup() {
        if (!warmup) return;
        warmup = false;
        currentRound = null;
        revision++;
    }

    /** Returns false when a duplicate round callback was already committed. */
    public boolean recordCurrentRound() {
        if (state != MatchState.RUNNING || warmup || currentRound == null
                || currentRound.phase() != RoundPhase.ENDED) {
            throw new IllegalStateException("no completed current round");
        }
        if (!submittedRoundIds.add(currentRound.id())) return false;

        Team winner = stableTeamOnSide(currentRound.winner().orElseThrow());
        if (winner != Team.T && winner != Team.CT) throw new IllegalStateException("invalid round winner");
        if (phase == MatchPhase.REGULATION) {
            addScore(winner);
            evaluateRegulation();
        } else if (phase == MatchPhase.OVERTIME) {
            addScore(winner);
            overtimeRoundInBlock++;
            if (winner == Team.T) overtimeTScore++;
            else overtimeCtScore++;
            evaluateOvertime();
        } else {
            throw new IllegalStateException("match phase is terminal");
        }
        revision++;
        return true;
    }

    /** Whether the match is over once {@code side} has won the current round. */
    public boolean endsIfWonBy(Team side) {
        if (state != MatchState.RUNNING) return false;
        Team winner = stableTeamOnSide(side);
        if (phase == MatchPhase.OVERTIME) return (winner == Team.T ? overtimeTScore : overtimeCtScore) + 1 >= 4;
        int target = rules.regulationTargetWins();
        int own = (winner == Team.T ? tScore : ctScore) + 1;
        int other = winner == Team.T ? ctScore : tScore;
        return own == target - 1 && other == target - 1 ? !rules.on(RoomRule.OVERTIME) : own >= target;
    }

    /** Whether the teams change sides after the current round. */
    public boolean lastRoundBeforeSwap() {
        return state == MatchState.RUNNING && halfStart(completedRounds() + 1, phase == MatchPhase.OVERTIME ? overtimeRoundInBlock + 1 : 0) == HalfStart.SWAP_SIDES;
    }

    /** Whether the next round to be played starts with new money and, maybe, new sides. */
    public boolean halfStartDue() { return nextHalfStart() != HalfStart.NONE; }

    /** What the next round to be played starts with. */
    public HalfStart nextHalfStart() { return halfStart(completedRounds(), overtimeRoundInBlock); }

    /**
     * Whether there is a round after this one that is played with the money {@code side} has then,
     * should it lose this one.
     */
    public boolean moneyCarriesOverIfLost(Team side) {
        if (state == MatchState.FINISHED || state == MatchState.CANCELLED) return false;
        Team winner = stableTeamOnSide(opposite(side));
        if (phase == MatchPhase.OVERTIME) {
            int wins = (winner == Team.T ? overtimeTScore : overtimeCtScore) + 1;
            int inBlock = overtimeRoundInBlock + 1;
            if (wins >= 4 || inBlock == 2 * SideSwapPolicy.OVERTIME_HALF) return false;
            return halfStart(completedRounds() + 1, inBlock) == HalfStart.NONE;
        }
        int target = rules.regulationTargetWins();
        int t = tScore + (winner == Team.T ? 1 : 0);
        int ct = ctScore + (winner == Team.CT ? 1 : 0);
        if (t >= target || ct >= target || t == target - 1 && ct == target - 1) return false;
        return halfStart(completedRounds() + 1, 0) == HalfStart.NONE;
    }

    private HalfStart halfStart(int completed, int roundInBlock) {
        return SideSwapPolicy.halfStart(phase, completed, rules.regulationTargetWins(), roundInBlock,
                rules.on(RoomRule.HALF_TIME));
    }

    private void addScore(Team winner) {
        if (winner == Team.T) tScore++;
        else ctScore++;
    }

    private void evaluateRegulation() {
        int target = rules.regulationTargetWins();
        int tieScore = target - 1;
        if (tScore == tieScore && ctScore == tieScore) {
            if (!rules.on(RoomRule.OVERTIME)) {
                finish(); // a draw
                return;
            }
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

    /** Ends the match because the whole of {@code stableLoser} has left it. */
    public void forfeit(Team stableLoser) {
        if (state == MatchState.FINISHED || state == MatchState.CANCELLED) {
            throw new IllegalStateException("match is terminal");
        }
        if (stableLoser != Team.T && stableLoser != Team.CT) throw new IllegalArgumentException("stableLoser");
        forfeitWinner = opposite(stableLoser);
        finish();
        revision++;
    }

    public void cancel() {
        if (state == MatchState.FINISHED || state == MatchState.CANCELLED) {
            throw new IllegalStateException("match is terminal");
        }
        state = MatchState.CANCELLED;
        revision++;
    }
}
