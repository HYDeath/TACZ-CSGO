package cn.yaoguang.csgoarena.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable per-player stake escrow state machine:
 *
 * <pre>
 * NONE -> OFFERING -> PENDING_CONFIRMATION -> CONFIRMED -> LOCKED
 * LOCKED -> SETTLING -> SETTLED
 * SETTLING -> PENDING_ADMIN_REVIEW (the win could not be paid out) -> SETTLED
 * SETTLING -> LOCKED (the settlement could not be written down for everybody, no money has moved)
 * CONFIRMED | LOCKED -> PENDING_ADMIN_REVIEW (nobody knows whether the money has moved) -> SETTLED
 * cancel path (any non-terminal state) -> REFUNDED
 * </pre>
 *
 * Every transition bumps {@code stakeVersion} and appends an audit line, so
 * stale operations are rejectable and the history is reviewable. External
 * money movement (freeze/refund/payout) is keyed by {@link #operationId(String)}
 * which embeds the escrow id, keeping MarketTax operations idempotent.
 */
public final class StakeEscrow {
    public enum State {
        NONE, OFFERING, PENDING_CONFIRMATION, CONFIRMED, LOCKED,
        SETTLING, PENDING_ADMIN_REVIEW, SETTLED, REFUNDED;

        public boolean terminal() { return this == SETTLED || this == REFUNDED; }
    }

    private final String escrowId;
    private final UUID roomId;
    private final UUID playerId;
    private final long amount;
    private final String itemSnapshot;
    private final List<String> audit;
    private State state;
    private long stakeVersion;
    private String matchId;
    private long payout = UNKNOWN_PAYOUT;

    /** Nobody knows what this player still has to get: only a person can find out. */
    public static final long UNKNOWN_PAYOUT = -1L;

    public StakeEscrow(String escrowId, UUID roomId, UUID playerId, long amount, String itemSnapshot) {
        this(escrowId, roomId, playerId, amount, itemSnapshot, State.NONE, 0L, "", new ArrayList<>());
    }

    public StakeEscrow(String escrowId, UUID roomId, UUID playerId, long amount, String itemSnapshot,
                       State state, long stakeVersion, String matchId, List<String> audit) {
        if (amount <= 0 && (itemSnapshot == null || itemSnapshot.isBlank())) {
            throw new IllegalArgumentException("stake needs an amount or an item snapshot");
        }
        this.escrowId = Objects.requireNonNull(escrowId, "escrowId");
        this.roomId = Objects.requireNonNull(roomId, "roomId");
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.amount = amount;
        this.itemSnapshot = itemSnapshot == null ? "" : itemSnapshot;
        this.state = Objects.requireNonNull(state, "state");
        this.stakeVersion = stakeVersion;
        this.matchId = matchId == null ? "" : matchId;
        this.audit = new ArrayList<>(audit);
    }

    public String escrowId() { return escrowId; }
    public UUID roomId() { return roomId; }
    public UUID playerId() { return playerId; }
    public long amount() { return amount; }
    public String itemSnapshot() { return itemSnapshot; }
    public State state() { return state; }
    public long stakeVersion() { return stakeVersion; }
    public String matchId() { return matchId; }
    public List<String> audit() { return List.copyOf(audit); }
    /** What the player gets out of the pot, 0 when he lost, {@link #UNKNOWN_PAYOUT} before the settlement. */
    public long payout() { return payout; }

    public void payout(long payout) { this.payout = payout; }

    public StakeEscrow copy() {
        StakeEscrow copy = new StakeEscrow(escrowId, roomId, playerId, amount, itemSnapshot, state, stakeVersion, matchId, audit);
        copy.payout = payout;
        return copy;
    }

    /** The money of the match is being shared out: nothing goes back to anybody any more. */
    public boolean settling() { return state == State.SETTLING || state == State.PENDING_ADMIN_REVIEW; }

    /** Deterministic idempotency key for a MarketTax operation of this escrow. */
    public String operationId(String phase) { return "csgo-stake-" + escrowId + "-" + phase; }

    /** Ledger pool id: one pool per room's match. */
    public String requestId() { return "csgo-stake-" + roomId + (matchId.isBlank() ? "" : "-" + matchId); }

    public void offer(String actor) { transition(State.NONE, State.OFFERING, actor, "offer"); }

    public void submitForConfirmation(String actor) {
        transition(State.OFFERING, State.PENDING_CONFIRMATION, actor, "submit");
    }

    public void confirm(String actor) {
        transition(State.PENDING_CONFIRMATION, State.CONFIRMED, actor, "confirm");
    }

    /** The money is asked for next. Whoever finds this after a crash knows under which match it may be held. */
    public void freezing(String matchId, String actor) {
        transition(State.CONFIRMED, State.CONFIRMED, actor, "freeze:" + matchId);
        this.matchId = matchId;
    }

    /** The economy has said no: nothing is held. */
    public void notFrozen(String actor) {
        transition(State.CONFIRMED, State.CONFIRMED, actor, "not-frozen");
        this.matchId = "";
    }

    public void lock(String matchId, String actor) {
        Objects.requireNonNull(matchId, "matchId");
        if (matchId.isBlank()) throw new IllegalArgumentException("matchId must not be blank");
        transition(State.CONFIRMED, State.LOCKED, actor, "lock:" + matchId);
        this.matchId = matchId;
    }

    /** @param payout what this player gets out of the pot; it is kept, so that a payment that fails can be made later */
    public void beginSettle(String actor, long payout) {
        transition(State.LOCKED, State.SETTLING, actor, "settling:" + payout);
        this.payout = payout;
    }

    public void toAdminReview(String actor) {
        transition(State.SETTLING, State.PENDING_ADMIN_REVIEW, actor, "await-admin-review");
    }

    /** Only before the first payment of the match: the stake can be given back again. */
    public void undoSettle(String actor) {
        transition(State.SETTLING, State.LOCKED, actor, "settlement-undone");
        this.payout = UNKNOWN_PAYOUT;
    }

    /** The economy cannot tell whether it took this stake, or whether it gave it back. */
    public void inDoubt(String actor, String note) {
        if (state.terminal() || settling()) throw new IllegalStateException("escrow already " + state);
        record(actor, "in-doubt:" + note + " (from " + state + ")");
        state = State.PENDING_ADMIN_REVIEW;
        payout = UNKNOWN_PAYOUT;
        stakeVersion++;
    }

    public void settle(String actor) {
        if (state == State.SETTLING) {
            record(actor, "settled");
            state = State.SETTLED;
            stakeVersion++;
            return;
        }
        transition(State.PENDING_ADMIN_REVIEW, State.SETTLED, actor, "settled");
    }

    /** Cancel path; legal from every non-terminal state. */
    public void refund(String actor, String reason) {
        if (state.terminal()) throw new IllegalStateException("escrow already " + state);
        record(actor, "refund:" + reason + " (from " + state + ")");
        state = State.REFUNDED;
        stakeVersion++;
    }

    /** True when external funds are held and a MarketTax refund is required on cancel. */
    public boolean fundsHeld() {
        return state == State.LOCKED || state == State.SETTLING || state == State.PENDING_ADMIN_REVIEW;
    }

    /** The economy was asked for the money, or has it: only the economy can say that there is nothing to give back. */
    public boolean mayBeHeld() { return fundsHeld() || state == State.CONFIRMED && !matchId.isBlank(); }

    /** What nobody knows about this stake: "freeze", "refund", or "" for the share of an older version. */
    public String doubt() {
        for (int i = audit.size() - 1; i >= 0; i--) {
            int at = audit.get(i).indexOf("|in-doubt:");
            if (at >= 0) return audit.get(i).substring(at + 10).split(" ")[0];
        }
        return "";
    }

    private void transition(State expected, State next, String actor, String note) {
        if (state != expected) {
            throw new IllegalStateException("illegal transition " + state + " -> " + next
                    + " (requires " + expected + ")");
        }
        record(actor, note);
        state = next;
        stakeVersion++;
    }

    private void record(String actor, String note) {
        audit.add(System.currentTimeMillis() + "|" + actor + "|" + note);
    }
}
