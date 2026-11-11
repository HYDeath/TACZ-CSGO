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
 * LOCKED -> SETTLING -> PENDING_ADMIN_REVIEW -> SETTLED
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

    public void lock(String matchId, String actor) {
        Objects.requireNonNull(matchId, "matchId");
        if (matchId.isBlank()) throw new IllegalArgumentException("matchId must not be blank");
        transition(State.CONFIRMED, State.LOCKED, actor, "lock:" + matchId);
        this.matchId = matchId;
    }

    public void beginSettle(String actor) { transition(State.LOCKED, State.SETTLING, actor, "settling"); }

    public void toAdminReview(String actor) {
        transition(State.SETTLING, State.PENDING_ADMIN_REVIEW, actor, "await-admin-review");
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
