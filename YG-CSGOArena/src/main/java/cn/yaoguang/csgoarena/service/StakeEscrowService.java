package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.StakeEscrow;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.MarketTaxPort;
import cn.yaoguang.csgoarena.storage.FileStakeLedger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.logging.Logger;

/**
 * Business transaction chain for player stakes. All state changes persist
 * through {@link FileStakeLedger} before external money moves, every MarketTax
 * call uses a deterministic operationId (idempotent retries), and settlement
 * marks SETTLED after a successful payout (failed payouts stay SETTLING).
 *
 * <p>When MarketTax is unavailable every freeze fails, which aborts the match
 * start — staked rooms can never start on a fake success.
 */
public final class StakeEscrowService {
    private static final String SYSTEM = "system";

    private final FileStakeLedger ledger;
    private final MarketTaxPort marketTax;
    private final Logger logger;

    public StakeEscrowService(FileStakeLedger ledger, MarketTaxPort marketTax, Logger logger) {
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.marketTax = marketTax;
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    // ── Offer / confirm ────────────────────────────────────────────────────────

    /** Creates the player's pending stake offer for a staked room (idempotent). */
    public synchronized StakeEscrow ensurePending(RoomSession session, UUID playerId) {
        Optional<StakeEscrow> existing = ledger.find(session.id(), playerId);
        if (existing.isPresent()) return existing.get();
        StakeEscrow escrow = new StakeEscrow(FileStakeLedger.escrowId(session.id(), playerId),
                session.id(), playerId, session.def().stakeAmount(), "");
        escrow.offer(playerId.toString());
        escrow.submitForConfirmation(playerId.toString());
        ledger.save(escrow);
        return escrow;
    }

    /** Player double-confirms their stake. Returns false when not confirmable. */
    public synchronized boolean confirm(RoomSession session, UUID playerId) {
        StakeEscrow escrow = ledger.find(session.id(), playerId).orElse(null);
        if (escrow == null || escrow.state() != StakeEscrow.State.PENDING_CONFIRMATION) return false;
        escrow.confirm(playerId.toString());
        ledger.save(escrow);
        return true;
    }

    public Optional<StakeEscrow> find(RoomSession session, UUID playerId) {
        return ledger.find(session.id(), playerId);
    }

    /** Every active non-spectator participant must have a CONFIRMED escrow. */
    public boolean allConfirmed(RoomSession session) {
        return session.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .allMatch(p -> ledger.find(session.id(), p.playerId())
                        .map(e -> e.state() == StakeEscrow.State.CONFIRMED).orElse(false));
    }

    // ── Lock (match start) ─────────────────────────────────────────────────────

    /**
     * Freezes every confirmed stake for the starting match. Freeze happens
     * before the LOCKED transition persists, so a crash in between is
     * recoverable through the idempotent operationId. Any failure refunds the
     * already-frozen stakes and the whole lock fails (match must not start).
     */
    public CompletionStage<Boolean> lockAll(RoomSession session, String matchId) {
        List<StakeEscrow> confirmed;
        List<StakeEscrow> strays;
        synchronized (this) {
            // Only players who actually fight this match may have money frozen. A
            // CONFIRMED escrow left behind by a lobby disconnect or by a switch to
            // spectator would otherwise be frozen and then paid to the winners.
            java.util.Set<UUID> combatants = new java.util.HashSet<>();
            session.participants().values().stream()
                    .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                    .forEach(p -> combatants.add(p.playerId()));
            List<StakeEscrow> ready = ledger.byRoom(session.id()).stream()
                    .filter(e -> e.state() == StakeEscrow.State.CONFIRMED).toList();
            confirmed = ready.stream().filter(e -> combatants.contains(e.playerId())).toList();
            strays = ready.stream().filter(e -> !combatants.contains(e.playerId())).toList();
        }
        for (StakeEscrow stray : strays) refundOne(stray, "not-in-match");
        if (marketTax == null) return CompletableFuture.completedFuture(false);
        String requestId = "csgo-stake-" + session.id() + "-" + matchId;
        List<CompletableFuture<Boolean>> freezes = new ArrayList<>();
        for (StakeEscrow escrow : confirmed) {
            freezes.add(marketTax.freezeStake(requestId, escrow.escrowId(),
                            escrow.operationId("lock-" + matchId), escrow.playerId(), escrow.amount(),
                            "CSGO stake for match " + matchId)
                    .toCompletableFuture()
                    .thenCompose(result -> {
                        boolean held = result.outcome() == MarketTaxPort.StakeOutcome.HELD
                                || result.outcome() == MarketTaxPort.StakeOutcome.ALREADY_HELD;
                        if (!held) {
                            logger.warning("Stake freeze rejected for " + escrow.escrowId()
                                    + ": " + result.outcome() + " " + result.message());
                            return CompletableFuture.completedFuture(false);
                        }
                        synchronized (this) {
                            if (escrow.state() == StakeEscrow.State.CONFIRMED) {
                                escrow.lock(matchId, SYSTEM);
                                ledger.save(escrow);
                                return CompletableFuture.completedFuture(true);
                            }
                        }
                        // The escrow was refunded (room closed, offer withdrawn) while the
                        // freeze was in flight: the money is held but nothing tracks it any
                        // more, so give it back now instead of leaving it frozen.
                        logger.warning("Stake " + escrow.escrowId() + " was " + escrow.state()
                                + " when its freeze for " + matchId + " completed; releasing the hold");
                        return releaseOrphanFreeze(requestId, escrow, matchId);
                    })
                    .exceptionally(error -> {
                        logger.warning("Stake freeze failed for " + escrow.escrowId() + ": " + error.getMessage());
                        return false;
                    }));
        }
        return CompletableFuture.allOf(freezes.toArray(CompletableFuture[]::new)).thenCompose(ignored -> {
            boolean allHeld = freezes.stream().allMatch(f -> Boolean.TRUE.equals(f.getNow(false)));
            if (allHeld) return CompletableFuture.completedFuture(true);
            return refundAll(session.id(), "stake lock incomplete").thenApply(v -> false);
        });
    }

    private CompletableFuture<Boolean> releaseOrphanFreeze(String requestId, StakeEscrow escrow, String matchId) {
        return marketTax.refundStake(requestId, escrow.escrowId(), refundOperationId(escrow, matchId),
                        "CSGO stake refund: freeze completed after cancel")
                .toCompletableFuture()
                .handle((result, error) -> {
                    boolean refunded = error == null && result != null
                            && (result.outcome() == MarketTaxPort.StakeOutcome.REFUNDED
                            || result.outcome() == MarketTaxPort.StakeOutcome.ALREADY_REFUNDED);
                    if (!refunded) {
                        logger.severe("Orphaned stake hold " + escrow.escrowId() + " in " + requestId
                                + " could not be released; admin action required: "
                                + (error != null ? error.getMessage()
                                : result == null ? "no result" : result.outcome() + " " + result.message()));
                    }
                    return false;
                });
    }

    /**
     * Refund idempotency key. It carries the match id: the escrow id is the
     * same for every match the player stakes in this room, so a key without it
     * would make a second match's refund look like a replay of the first.
     */
    static String refundOperationId(StakeEscrow escrow, String matchId) {
        return escrow.operationId(matchId == null || matchId.isBlank() ? "refund" : "refund-" + matchId);
    }

    // ── Settlement ─────────────────────────────────────────────────────────────

    /**
     * Splits the whole pot among the winning team's locked stakes and marks
     * every escrow SETTLED after payout. Payouts are idempotent per winner;
     * a failed payout keeps the escrow in SETTLING for admin retry.
     */
    public CompletionStage<Void> settleAll(RoomSession session, String matchId,
                                           Team winner, Map<UUID, Team> teams) {
        List<StakeEscrow> pot;
        synchronized (this) {
            pot = ledger.byRoom(session.id()).stream()
                    .filter(e -> e.state() == StakeEscrow.State.LOCKED && e.matchId().equals(matchId))
                    .toList();
            for (StakeEscrow escrow : pot) {
                escrow.beginSettle(SYSTEM);
                ledger.save(escrow);
            }
        }
        if (pot.isEmpty()) return CompletableFuture.completedFuture(null);
        long total = pot.stream().mapToLong(StakeEscrow::amount).sum();
        List<UUID> winners = pot.stream().map(StakeEscrow::playerId)
                .filter(id -> teams.get(id) == winner).toList();
        if (marketTax == null || winners.isEmpty()) {
            logger.warning("Stake settlement for " + matchId + " has no payable winner; refunding pot.");
            return refundSettling(pot, "no-payable-winner");
        }
        String requestId = "csgo-stake-" + session.id() + "-" + matchId;
        long share = total / winners.size();
        long remainder = total - share * winners.size();
        List<CompletableFuture<Boolean>> payouts = new ArrayList<>();
        for (int i = 0; i < winners.size(); i++) {
            UUID recipient = winners.get(i);
            long amount = share + (i == 0 ? remainder : 0);
            if (amount <= 0) continue;
            payouts.add(marketTax.settleStakePayout(requestId,
                            "csgo-stake-payout-" + matchId + "-" + recipient, recipient, amount,
                            "CSGO stake winnings for match " + matchId)
                    .toCompletableFuture()
                    .thenApply(result -> {
                        boolean paid = result.outcome() == MarketTaxPort.StakeOutcome.PAID
                                || result.outcome() == MarketTaxPort.StakeOutcome.ALREADY_PAID;
                        if (!paid) logger.severe("Stake payout failed for " + recipient + " in " + matchId
                                + ": " + result.outcome() + " " + result.message());
                        return paid;
                    })
                    .exceptionally(error -> {
                        logger.severe("Stake payout threw for " + recipient + " in " + matchId
                                + ": " + error.getMessage());
                        return false;
                    }));
        }
        return CompletableFuture.allOf(payouts.toArray(CompletableFuture[]::new)).thenAccept(ignored -> {
            boolean allPaid = payouts.stream().allMatch(f -> Boolean.TRUE.equals(f.getNow(false)));
            if (allPaid) {
                markSettled(pot);
            } else {
                logger.severe("Stake settlement for " + matchId
                        + " incomplete; escrows stay SETTLING for admin retry.");
            }
        });
    }

    private synchronized void markSettled(List<StakeEscrow> pot) {
        for (StakeEscrow escrow : pot) {
            if (escrow.state() == StakeEscrow.State.SETTLING) {
                escrow.settle(SYSTEM);
                ledger.save(escrow);
            }
        }
    }

    private CompletionStage<Void> refundSettling(List<StakeEscrow> pot, String reason) {
        List<CompletableFuture<Boolean>> refunds = new ArrayList<>();
        for (StakeEscrow escrow : pot) refunds.add(refundOne(escrow, reason).toCompletableFuture());
        return CompletableFuture.allOf(refunds.toArray(CompletableFuture[]::new));
    }

    /** Admin approves the reviewed settlement; escrows become terminal SETTLED. */
    public synchronized int adminApprove(UUID roomId, String admin) {
        int approved = 0;
        for (StakeEscrow escrow : ledger.byRoom(roomId)) {
            if (escrow.state() == StakeEscrow.State.PENDING_ADMIN_REVIEW) {
                escrow.settle(admin);
                ledger.save(escrow);
                approved++;
            }
        }
        return approved;
    }

    // ── Cancel / refund ────────────────────────────────────────────────────────

    /** Cancels one player's pre-settlement escrow (leave in lobby, offer withdrawn). */
    public CompletionStage<Boolean> cancel(RoomSession session, UUID playerId, String reason) {
        StakeEscrow escrow;
        synchronized (this) {
            escrow = ledger.find(session.id(), playerId).orElse(null);
        }
        if (escrow == null || escrow.state().terminal()) return CompletableFuture.completedFuture(false);
        return refundOne(escrow, reason).thenApply(done -> done);
    }

    /**
     * Refunds every pre-settlement escrow of a room (aborted start, forced
     * close). Escrows already SETTLING or under admin review are never touched
     * — their money moved and only an admin may resolve them.
     */
    public CompletionStage<Void> refundAll(UUID roomId, String reason) {
        List<StakeEscrow> targets;
        synchronized (this) {
            targets = ledger.byRoom(roomId).stream()
                    .filter(e -> !e.state().terminal())
                    .filter(e -> e.state() != StakeEscrow.State.SETTLING
                            && e.state() != StakeEscrow.State.PENDING_ADMIN_REVIEW)
                    .toList();
        }
        List<CompletableFuture<Boolean>> refunds = new ArrayList<>();
        for (StakeEscrow escrow : targets) refunds.add(refundOne(escrow, reason).toCompletableFuture());
        return CompletableFuture.allOf(refunds.toArray(CompletableFuture[]::new));
    }

    private CompletionStage<Boolean> refundOne(StakeEscrow escrow, String reason) {
        if (!escrow.fundsHeld()) {
            synchronized (this) {
                if (!escrow.state().terminal()) {
                    escrow.refund(SYSTEM, reason);
                    ledger.save(escrow);
                }
            }
            return CompletableFuture.completedFuture(true);
        }
        if (marketTax == null) {
            logger.severe("Cannot refund held stake " + escrow.escrowId() + ": MarketTax unavailable");
            return CompletableFuture.completedFuture(false);
        }
        return marketTax.refundStake(escrow.requestId(), escrow.escrowId(),
                        refundOperationId(escrow, escrow.matchId()), "CSGO stake refund: " + reason)
                .toCompletableFuture()
                .thenApply(result -> {
                    boolean refunded = result.outcome() == MarketTaxPort.StakeOutcome.REFUNDED
                            || result.outcome() == MarketTaxPort.StakeOutcome.ALREADY_REFUNDED
                            || result.outcome() == MarketTaxPort.StakeOutcome.NOT_FOUND;
                    if (refunded) {
                        synchronized (this) {
                            if (!escrow.state().terminal()) {
                                escrow.refund(SYSTEM, reason);
                                ledger.save(escrow);
                            }
                        }
                    } else {
                        logger.severe("Stake refund rejected for " + escrow.escrowId()
                                + ": " + result.outcome() + " " + result.message());
                    }
                    return refunded;
                })
                .exceptionally(error -> {
                    logger.severe("Stake refund failed for " + escrow.escrowId() + ": " + error.getMessage());
                    return false;
                });
    }

    // ── Crash recovery ─────────────────────────────────────────────────────────

    /**
     * Startup recovery: rooms and matches never survive a restart, so held
     * pre-settlement stakes are refunded and offers are voided. Escrows under
     * admin review (or mid-settlement) are preserved for the admin.
     */
    public void recoverAtStartup() {
        for (StakeEscrow escrow : ledger.all()) {
            switch (escrow.state()) {
                case OFFERING, PENDING_CONFIRMATION, CONFIRMED -> {
                    synchronized (this) {
                        escrow.refund(SYSTEM, "server-restart");
                        ledger.save(escrow);
                    }
                }
                case LOCKED -> refundOne(escrow, "server-restart").toCompletableFuture()
                        .thenAccept(done -> {
                            if (!Boolean.TRUE.equals(done)) {
                                logger.severe("Stake " + escrow.escrowId()
                                        + " could not be refunded at startup; admin review required.");
                            }
                        });
                case SETTLING, PENDING_ADMIN_REVIEW -> logger.warning("Stake " + escrow.escrowId()
                        + " awaits admin review after restart (" + escrow.state() + ").");
                default -> { }
            }
        }
    }

    public List<StakeEscrow> escrowsOf(UUID roomId) { return ledger.byRoom(roomId); }
}
