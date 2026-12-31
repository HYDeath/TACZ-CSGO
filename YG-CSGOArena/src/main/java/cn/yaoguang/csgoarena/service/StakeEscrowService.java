package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.StakeEscrow;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.MarketTaxPort;
import cn.yaoguang.csgoarena.storage.FileStakeLedger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.logging.Logger;

import static cn.yaoguang.csgoarena.service.MoneyCalls.ask;

/**
 * Business transaction chain for player stakes. All state changes persist
 * through {@link FileStakeLedger} before external money moves, every MarketTax
 * call uses a deterministic operationId (idempotent retries), and settlement
 * marks SETTLED after a successful payout (failed payouts wait in PENDING_ADMIN_REVIEW).
 *
 * <p>When MarketTax is unavailable every freeze fails, which aborts the match
 * start — staked rooms can never start on a fake success.
 */
public final class StakeEscrowService {
    private static final String SYSTEM = "system";
    private static final String LOOK = "Look at the balance of the player, then /csgo admin stake ";

    private final FileStakeLedger ledger;
    private volatile MarketTaxPort marketTax;
    /** Stakes the economy is asked for right now; the value says why it goes back as soon as the answer is there, "" when it stays. */
    private final Map<String, String> freezing = new HashMap<>();
    /** Stakes with a refund or a payout on its way: nobody closes them before the economy has answered. */
    private final java.util.Set<String> moving = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Logger logger;

    public StakeEscrowService(FileStakeLedger ledger, MarketTaxPort marketTax, Logger logger) {
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.marketTax = marketTax;
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    // ── Offer / confirm ────────────────────────────────────────────────────────

    /** Creates the player's pending stake offer for a staked room (idempotent). */
    public synchronized StakeEscrow ensurePending(RoomSession session, UUID playerId) {
        StakeEscrow existing = ledger.find(session.id(), playerId).orElse(null);
        if (existing != null) {
            if (existing.mayBeHeld() || existing.state().terminal()
                    || existing.amount() == session.def().stakeAmount()) return existing;
            // The room asks for another amount now: the old offer is void.
            existing.refund(SYSTEM, "stake-changed");
            ledger.save(existing);
        }
        StakeEscrow escrow = new StakeEscrow(FileStakeLedger.escrowId(session.id(), playerId),
                session.id(), playerId, session.def().stakeAmount(), "");
        escrow.offer(playerId.toString());
        escrow.submitForConfirmation(playerId.toString());
        ledger.save(escrow);
        return escrow;
    }

    /** Player double-confirms their stake. Returns false when not confirmable. */
    public synchronized boolean confirm(RoomSession session, UUID playerId) {
        if (session.rulesUnread()) return false;
        StakeEscrow escrow = ledger.find(session.id(), playerId).orElse(null);
        if (escrow == null || escrow.state() != StakeEscrow.State.PENDING_CONFIRMATION) return false;
        if (escrow.amount() != session.def().stakeAmount()) return false;
        escrow.confirm(playerId.toString());
        ledger.save(escrow);
        return true;
    }

    public Optional<StakeEscrow> find(RoomSession session, UUID playerId) {
        return ledger.find(session.id(), playerId);
    }

    /** Whether the room still has money of somebody, or may have it. */
    public boolean held(UUID roomId) { return ledger.byRoom(roomId).stream().anyMatch(StakeEscrow::mayBeHeld); }

    /** Every active non-spectator participant must have a CONFIRMED escrow over the room's stake. */
    public boolean allConfirmed(RoomSession session) {
        return session.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .allMatch(p -> confirmed(session, p.playerId()));
    }

    /** Whether this player has agreed to what the room asks for now. */
    public boolean confirmed(RoomSession session, UUID playerId) {
        return session.def().stakeAmount() > 0 && ledger.find(session.id(), playerId)
                .map(e -> e.state() == StakeEscrow.State.CONFIRMED && !e.mayBeHeld() && e.amount() == session.def().stakeAmount()).orElse(false);
    }

    // ── Lock (match start) ─────────────────────────────────────────────────────

    /**
     * Freezes every confirmed stake for the starting match. The match is noted
     * in the escrow before, so that whoever ends it later, also at the next start,
     * knows that the economy may hold the money. Any failure refunds the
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
                    .filter(e -> e.state() == StakeEscrow.State.CONFIRMED && !e.mayBeHeld()).toList();
            confirmed = ready.stream().filter(e -> combatants.contains(e.playerId())).toList();
            strays = ready.stream().filter(e -> !combatants.contains(e.playerId())).toList();
        }
        for (StakeEscrow stray : strays) refundOne(stray, "not-in-match");
        if (marketTax == null) return CompletableFuture.completedFuture(false);
        String requestId = "csgo-stake-" + session.id() + "-" + matchId;
        List<CompletableFuture<Boolean>> freezes = new ArrayList<>();
        for (StakeEscrow escrow : confirmed) {
            synchronized (this) {
                if (escrow.state() == StakeEscrow.State.CONFIRMED) escrow.freezing(matchId, SYSTEM);
                if (escrow.state() != StakeEscrow.State.CONFIRMED || !saved(escrow)) {
                    freezes.add(CompletableFuture.completedFuture(false));
                    continue;
                }
                freezing.put(escrow.escrowId(), "");
            }
            freezes.add(ask(() -> marketTax.freezeStake(requestId, escrow.escrowId(),
                            escrow.operationId("lock-" + matchId), escrow.playerId(), escrow.amount(),
                            "CSGO stake for match " + matchId))
                    .handle((result, error) -> frozen(escrow, matchId, result, error)));
        }
        return CompletableFuture.allOf(freezes.toArray(CompletableFuture[]::new)).thenCompose(ignored -> {
            boolean allHeld = freezes.stream().allMatch(f -> Boolean.TRUE.equals(f.getNow(false)));
            if (allHeld) return CompletableFuture.completedFuture(true);
            return refundAll(session.id(), "stake lock incomplete").thenApply(v -> false);
        });
    }

    /** The answer to a freeze has come. What is held without a match goes back, also when the room was closed in between. */
    private boolean frozen(StakeEscrow escrow, String matchId, MarketTaxPort.StakeResult result, Throwable error) {
        String cancelled;
        synchronized (this) {
            cancelled = freezing.remove(escrow.escrowId());
            boolean held = result != null && (result.outcome() == MarketTaxPort.StakeOutcome.HELD
                    || result.outcome() == MarketTaxPort.StakeOutcome.ALREADY_HELD);
            if (held && "".equals(cancelled)) {
                escrow.lock(matchId, SYSTEM);
                if (saved(escrow)) return true;
            } else if (result != null && result.outcome() == MarketTaxPort.StakeOutcome.IN_DOUBT) {
                inDoubt(escrow, "freeze");
            } else if (result != null && !held) {
                logger.warning("Stake freeze rejected for " + escrow.escrowId() + ": " + result.outcome() + " " + result.message());
                escrow.notFrozen(SYSTEM);
                saved(escrow);
            } else if (result == null) {
                // The money may be gone all the same: whoever gives it back asks the economy for it.
                logger.warning("Stake freeze failed for " + escrow.escrowId() + ": " + (error == null ? "no result" : error.getMessage()));
            }
        }
        if (cancelled != null && !cancelled.isEmpty()) refundOne(escrow, cancelled);
        return false;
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

    /** What everybody wins or loses when the match is settled with these teams; ask before {@link #settleAll}. */
    public synchronized Map<UUID, Long> outcome(RoomSession session, String matchId, Team winner, Map<UUID, Team> teams) {
        List<StakeEscrow> pot = ledger.byRoom(session.id()).stream()
                .filter(e -> e.state() == StakeEscrow.State.LOCKED && e.matchId().equals(matchId)).toList();
        List<UUID> winners = pot.stream().map(StakeEscrow::playerId).filter(id -> teams.get(id) == winner).toList();
        if (marketTax == null || winners.isEmpty()) return Map.of();
        long total = pot.stream().mapToLong(StakeEscrow::amount).sum();
        Map<UUID, Long> outcome = new HashMap<>();
        pot.forEach(escrow -> {
            int place = winners.indexOf(escrow.playerId());
            outcome.put(escrow.playerId(), (place < 0 ? 0 : share(total, winners.size(), place)) - escrow.amount());
        });
        return outcome;
    }

    /** What nobody can have a part of goes to the first. */
    private static long share(long total, int winners, int place) {
        return total / winners + (place == 0 ? total % winners : 0);
    }

    /** Everybody has his money; something is still to be paid; only an admin can say. */
    public enum Settled { PAID, WAITS, IN_DOUBT }

    /** @param refund nobody wins: everybody gets his own stake back */
    public record Settlement(boolean refund, CompletionStage<Settled> done) {}

    /**
     * Splits the whole pot among the winning team's locked stakes. What everybody gets is written
     * down before any money moves; whoever got his part is SETTLED. A payment that fails waits in
     * PENDING_ADMIN_REVIEW and is made again at the next start or when an admin approves it. When it
     * cannot be written down for everybody, all of them get their stakes back.
     */
    public Settlement settleAll(RoomSession session, String matchId,
                                              Team winner, Map<UUID, Team> teams) {
        List<StakeEscrow> pot;
        List<UUID> winners;
        boolean written = true;
        MarketTaxPort bank = marketTax;
        synchronized (this) {
            pot = ledger.byRoom(session.id()).stream()
                    .filter(e -> e.state() == StakeEscrow.State.LOCKED && e.matchId().equals(matchId))
                    .toList();
            winners = pot.stream().map(StakeEscrow::playerId)
                    .filter(id -> teams.get(id) == winner).toList();
            if (bank != null && !winners.isEmpty()) {
                long total = pot.stream().mapToLong(StakeEscrow::amount).sum();
                for (StakeEscrow escrow : pot) {
                    int place = winners.indexOf(escrow.playerId());
                    escrow.beginSettle(SYSTEM, place < 0 ? 0 : share(total, winners.size(), place));
                    written = saved(escrow);
                    if (!written) break;
                }
                if (!written) undoSettle(pot);
            }
        }
        if (pot.isEmpty()) return new Settlement(true, CompletableFuture.completedFuture(Settled.PAID));
        if (bank == null || winners.isEmpty() || !written) {
            logger.warning("Stake settlement for " + matchId + (written ? " has no payable winner" : " cannot be written down") + "; refunding pot.");
            return new Settlement(true, refundEach(pot, written ? "no-payable-winner" : "settlement-not-written").thenApply(done -> done ? Settled.PAID
                    : pot.stream().anyMatch(escrow -> escrow.state() == StakeEscrow.State.PENDING_ADMIN_REVIEW) ? Settled.IN_DOUBT : Settled.WAITS));
        }
        List<CompletableFuture<Payout>> payouts = pot.stream().map(escrow -> payOut(escrow, SYSTEM)).toList();
        return new Settlement(false, CompletableFuture.allOf(payouts.toArray(CompletableFuture[]::new)).thenApply(ignored ->
                payouts.stream().anyMatch(f -> f.join() == Payout.IN_DOUBT) ? Settled.IN_DOUBT
                        : payouts.stream().allMatch(f -> f.join() == Payout.PAID) ? Settled.PAID : Settled.WAITS));
    }

    /** Nothing has been paid yet: the stakes of the match are held as before it ended. */
    private void undoSettle(List<StakeEscrow> pot) {
        for (StakeEscrow escrow : pot) {
            if (escrow.state() != StakeEscrow.State.SETTLING) continue;
            escrow.undoSettle(SYSTEM);
            saved(escrow);
        }
    }

    /** For everything after which the money has moved already or does not move: an error of the disk must stop nothing else. */
    private boolean saved(StakeEscrow escrow) {
        try {
            ledger.save(escrow);
            return true;
        } catch (RuntimeException error) {
            logger.severe("Stake " + escrow.escrowId() + " (" + escrow.state() + ") is not on the disk: " + error.getMessage());
            return false;
        }
    }

    /** Nobody knows where the money of this stake is: only an admin can end it. */
    private synchronized void inDoubt(StakeEscrow escrow, String what) {
        if (escrow.state().terminal() || escrow.settling()) return;
        escrow.inDoubt(SYSTEM, what);
        saved(escrow);
        logger.severe("Stake of " + escrow.amount() + " of " + escrow.playerId() + ": nobody knows how the " + what
                + " ended. " + LOOK + escrow.roomId() + " approve");
    }

    private enum Payout { PAID, WAITS, IN_DOUBT }

    /** The id of the operation is the same each time, so that nobody is ever paid twice. */
    private CompletableFuture<Payout> payOut(StakeEscrow escrow, String actor) {
        if (escrow.payout() == 0L) return CompletableFuture.completedFuture(paid(escrow, actor));
        MarketTaxPort bank = marketTax;
        moving.add(escrow.escrowId());
        return ask(() -> {
            if (bank == null) throw new IllegalStateException("no economy");
            return bank.settleStakePayout(escrow.requestId(),
                    "csgo-stake-payout-" + escrow.matchId() + "-" + escrow.playerId(), escrow.playerId(), escrow.payout(),
                    "CSGO stake winnings for match " + escrow.matchId());
        }).handle((result, error) -> {
            if (error == null && result != null && (result.outcome() == MarketTaxPort.StakeOutcome.PAID
                    || result.outcome() == MarketTaxPort.StakeOutcome.ALREADY_PAID)) return paid(escrow, actor);
            boolean doubt = error == null && result != null && result.outcome() == MarketTaxPort.StakeOutcome.IN_DOUBT;
            logger.severe("Stake payout of " + escrow.payout() + " failed for " + escrow.playerId() + " in " + escrow.matchId()
                    + ": " + (error != null ? error.getMessage() : result == null ? "no result" : result.outcome() + " " + result.message())
                    + (doubt ? "; it may have arrived and is not made again. " + LOOK
                    : "; it is made again at the next start or by /csgo admin stake ") + escrow.roomId() + " approve");
            synchronized (this) {
                if (escrow.state() == StakeEscrow.State.SETTLING) {
                    escrow.toAdminReview(SYSTEM);
                    saved(escrow);
                }
            }
            return doubt ? Payout.IN_DOUBT : Payout.WAITS;
        }).whenComplete((payout, error) -> moving.remove(escrow.escrowId()));
    }

    private synchronized Payout paid(StakeEscrow escrow, String actor) {
        if (escrow.settling()) {
            escrow.settle(actor);
            saved(escrow);
        }
        return Payout.PAID;
    }

    private CompletionStage<Boolean> refundEach(List<StakeEscrow> pot, String reason) {
        List<CompletableFuture<Boolean>> refunds = new ArrayList<>();
        for (StakeEscrow escrow : pot) refunds.add(refundOne(escrow, reason).toCompletableFuture());
        return CompletableFuture.allOf(refunds.toArray(CompletableFuture[]::new)).thenApply(ignored ->
                refunds.stream().allMatch(f -> Boolean.TRUE.equals(f.getNow(false))));
    }

    /** How many payments were made now, how many still wait, and what the admin has to look after himself. */
    public record Approved(int paid, int waiting, List<StakeEscrow> byHand) {}

    /**
     * An admin has the payments made that failed, and what a room that is gone still holds given back. Where nobody
     * knows whether the money has moved, or how much it is, no money moves here either: the stake is closed and the
     * admin is told about it.
     *
     * @param live whether the room is still there; its stakes that are held then belong to a match
     */
    public CompletionStage<Approved> adminApprove(UUID roomId, String admin, boolean live) {
        List<StakeEscrow> waiting = open(roomId, live);
        List<CompletableFuture<Payout>> payouts = waiting.stream().map(escrow -> !escrow.settling()
                ? refundOne(escrow, "admin").toCompletableFuture().thenApply(done -> done ? Payout.PAID : escrow.settling() ? Payout.IN_DOUBT : Payout.WAITS)
                : escrow.payout() == StakeEscrow.UNKNOWN_PAYOUT ? CompletableFuture.completedFuture(Payout.IN_DOUBT) : payOut(escrow, admin)).toList();
        return CompletableFuture.allOf(payouts.toArray(CompletableFuture[]::new)).thenApply(ignored -> {
            int paid = 0;
            List<StakeEscrow> byHand = new ArrayList<>();
            for (int i = 0; i < waiting.size(); i++) {
                if (payouts.get(i).join() == Payout.PAID) paid++;
                else if (payouts.get(i).join() == Payout.IN_DOUBT) closeByHand(waiting.get(i), admin).ifPresent(byHand::add);
            }
            return new Approved(paid, waiting.size() - paid - byHand.size(), byHand);
        });
    }

    /** The admin has paid by hand what the economy refuses: no money moves, and nothing is tried again. */
    public List<StakeEscrow> adminClose(UUID roomId, String admin, boolean live) {
        return open(roomId, live).stream().flatMap(escrow -> closeByHand(escrow, admin).stream()).toList();
    }

    /** What waits for an admin; stakes of a room that is still there belong to its match. */
    private synchronized List<StakeEscrow> open(UUID roomId, boolean live) {
        return ledger.byRoom(roomId).stream().filter(e -> !moving.contains(e.escrowId())).filter(e -> e.state() == StakeEscrow.State.PENDING_ADMIN_REVIEW
                || !live && e.mayBeHeld() && e.state() != StakeEscrow.State.SETTLING && !freezing.containsKey(e.escrowId())).toList();
    }

    /** Everything that waits for an admin, whatever the room. */
    public List<StakeEscrow> waiting(java.util.function.Predicate<UUID> live) {
        return ledger.all().stream().map(StakeEscrow::roomId).distinct().flatMap(room -> open(room, live.test(room)).stream()).toList();
    }

    /** @return the closed stake; none when its money is on its way or has arrived, or when it cannot be written: the next start would pay it again */
    private synchronized Optional<StakeEscrow> closeByHand(StakeEscrow escrow, String admin) {
        if (!escrow.mayBeHeld() || moving.contains(escrow.escrowId())
                || ledger.find(escrow.roomId(), escrow.playerId()).orElse(null) != escrow) return Optional.empty();
        StakeEscrow closed = escrow.copy();
        if (!closed.settling()) closed.inDoubt(admin, "closed");
        closed.settle(admin);
        if (!saved(closed)) return Optional.empty();
        logger.warning("Stake " + escrow.escrowId() + " in " + escrow.matchId() + " was closed by " + admin + " without a payment: stake "
                + escrow.amount() + ", payout " + (escrow.payout() == StakeEscrow.UNKNOWN_PAYOUT ? "unknown" : escrow.payout()));
        return Optional.of(closed);
    }

    // ── Cancel / refund ────────────────────────────────────────────────────────

    /** Cancels one player's pre-settlement escrow (leave in lobby, offer withdrawn). */
    public CompletionStage<Boolean> cancel(RoomSession session, UUID playerId, String reason) {
        StakeEscrow escrow;
        synchronized (this) {
            escrow = ledger.find(session.id(), playerId).orElse(null);
        }
        // While the pot is shared out nobody takes his stake back, and what he won is not written off.
        if (escrow == null || escrow.state().terminal() || escrow.settling()) return CompletableFuture.completedFuture(false);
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
                    .filter(e -> !e.settling())
                    .toList();
        }
        List<CompletableFuture<Boolean>> refunds = new ArrayList<>();
        for (StakeEscrow escrow : targets) refunds.add(refundOne(escrow, reason).toCompletableFuture());
        return CompletableFuture.allOf(refunds.toArray(CompletableFuture[]::new));
    }

    private CompletionStage<Boolean> refundOne(StakeEscrow escrow, String reason) {
        boolean asked;
        synchronized (this) {
            // The freeze may be finishing right now: look and write in one step, or a stake
            // that has just been frozen is written off as "nothing held".
            if (freezing.computeIfPresent(escrow.escrowId(), (id, before) -> reason) != null) return CompletableFuture.completedFuture(false);
            if (escrow.settling()) return CompletableFuture.completedFuture(false);
            if (!escrow.mayBeHeld()) {
                if (!escrow.state().terminal()) {
                    escrow.refund(SYSTEM, reason);
                    saved(escrow);
                }
                return CompletableFuture.completedFuture(true);
            }
            asked = escrow.state() == StakeEscrow.State.CONFIRMED;
            moving.add(escrow.escrowId());
        }
        MarketTaxPort bank = marketTax;
        return ask(() -> bank.refundStake(escrow.requestId(), escrow.escrowId(),
                        refundOperationId(escrow, escrow.matchId()), "CSGO stake refund: " + reason))
                .handle((result, error) -> {
                    MarketTaxPort.StakeOutcome outcome = result == null ? null : result.outcome();
                    // Only when nobody knows whether it was ever taken. Another economy, or a new ledger, does not know what was held either.
                    boolean nothing = asked && outcome == MarketTaxPort.StakeOutcome.NOT_FOUND;
                    if (nothing) logger.warning("Stake of " + escrow.amount() + " of " + escrow.playerId() + " in " + escrow.matchId()
                            + " is void: the economy was asked for it when the match began, and knows of no such stake now.");
                    if (nothing || outcome == MarketTaxPort.StakeOutcome.REFUNDED || outcome == MarketTaxPort.StakeOutcome.ALREADY_REFUNDED) {
                        synchronized (this) {
                            if (!escrow.state().terminal()) {
                                escrow.refund(SYSTEM, reason);
                                saved(escrow);
                            }
                        }
                        return true;
                    }
                    if (outcome == MarketTaxPort.StakeOutcome.IN_DOUBT) inDoubt(escrow, asked ? "freeze" : "refund");
                    else logger.severe("Stake of " + escrow.amount() + " of " + escrow.playerId() + " in " + escrow.matchId() + " is not given back: "
                            + (result == null ? String.valueOf(error) : outcome + " " + result.message()) + ". It is tried again at the next start or by /csgo admin stake "
                            + escrow.roomId() + " approve");
                    return false;
                }).whenComplete((back, error) -> moving.remove(escrow.escrowId()));
    }

    // ── Crash recovery ─────────────────────────────────────────────────────────

    public void setMarketTax(MarketTaxPort marketTax) { this.marketTax = marketTax; }

    /**
     * Startup recovery: rooms and matches never survive a restart, so held
     * pre-settlement stakes are refunded and offers are voided. What a winner
     * has not got yet is paid now; what cannot be paid stays for the admin.
     */
    public void recoverAtStartup() {
        List<StakeEscrow> all = ledger.all();
        synchronized (this) {
            // The server died while the shares were written down: the first payment comes after the last of them, so nobody has been paid.
            java.util.Set<String> unwritten = new java.util.HashSet<>();
            for (StakeEscrow escrow : all) if (escrow.state() == StakeEscrow.State.LOCKED) unwritten.add(escrow.requestId());
            undoSettle(all.stream().filter(escrow -> unwritten.contains(escrow.requestId())).toList());
        }
        for (StakeEscrow escrow : all) {
            switch (escrow.state()) {
                case OFFERING, PENDING_CONFIRMATION, CONFIRMED, LOCKED -> refundOne(escrow, "server-restart");
                case SETTLING, PENDING_ADMIN_REVIEW -> {
                    if (escrow.payout() == StakeEscrow.UNKNOWN_PAYOUT) unknown(escrow);
                    else payOut(escrow, SYSTEM).thenAccept(done -> {
                        if (done == Payout.PAID && escrow.payout() > 0) logger.info("Stake payout of " + escrow.payout() + " for "
                                + escrow.playerId() + " in " + escrow.matchId() + " is made now.");
                    });
                }
                default -> { }
            }
        }
    }

    /** From a version that did not note who gets how much, or money of which nobody knows where it is. */
    private synchronized void unknown(StakeEscrow escrow) {
        if (escrow.state() == StakeEscrow.State.SETTLING) {
            escrow.toAdminReview(SYSTEM);
            saved(escrow);
        }
        logger.warning("Stake of " + escrow.amount() + " of " + escrow.playerId() + " in " + escrow.matchId()
                + ": nobody knows whether he has his money. " + LOOK + escrow.roomId() + " approve");
    }

    public List<StakeEscrow> escrowsOf(UUID roomId) { return ledger.byRoom(roomId); }
}
