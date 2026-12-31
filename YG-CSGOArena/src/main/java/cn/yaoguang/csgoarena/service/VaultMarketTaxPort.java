package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.EconomyGateway;
import cn.yaoguang.csgoarena.port.MarketTaxPort;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.logging.Logger;

/**
 * Money port for servers without YG-MarketTax, on top of a plain player economy (Vault).
 *
 * <ul>
 *   <li>Official rewards are minted by the server: a reservation is only a budget, and each
 *       payment is a deposit bounded by what is left of it.</li>
 *   <li>A stake is withdrawn from the player when it is frozen. A refund deposits it back;
 *       the first payout of a match moves every held stake of that match into its pot, and
 *       payouts are bounded by the pot.</li>
 *   <li>Every operation is idempotent by its id, and the state is saved to a file so restarts
 *       (and {@code StakeEscrowService.recoverAtStartup}) still find held stakes.</li>
 *   <li>That a payment is being made is saved before the money moves. Without that no money moves;
 *       if the server dies in between, the payment is in doubt and is never made again by itself.</li>
 * </ul>
 * There is no alt-account check, so every player is eligible.
 */
public final class VaultMarketTaxPort implements MarketTaxPort {
    /** FREEZING and REFUNDING: the money is moving right now, or nobody knows whether it has. */
    enum HoldState { FREEZING, HELD, REFUNDING, REFUNDED, SETTLED }

    private enum Moved { YES, NO, UNKNOWN }

    record Hold(String requestId, UUID player, long amount, HoldState state, String lockOperation) {
        Hold as(HoldState next) { return new Hold(requestId, player, amount, next, lockOperation); }

        /** Held for this match and not shared out yet. */
        boolean in(String match) { return state == HoldState.HELD && requestId.equals(match); }
    }

    private final EconomyGateway economy;
    private final Path file;
    private final Logger logger;
    private final Map<String, Long> budgets = new LinkedHashMap<>();
    private final Set<String> payments = new HashSet<>();
    /** Rewards that are being paid right now, with who gets how much. */
    private final Map<String, String> paying = new LinkedHashMap<>();
    private final Map<String, Hold> holds = new LinkedHashMap<>();
    private final Set<String> operations = new HashSet<>();
    /** Payouts of stakes that were begun and of which nobody knows the end. */
    private final Set<String> doubts = new HashSet<>();
    private final Map<String, Long> pots = new LinkedHashMap<>();

    public VaultMarketTaxPort(EconomyGateway economy, Path file, Logger logger) {
        this.economy = Objects.requireNonNull(economy, "economy");
        this.file = Objects.requireNonNull(file, "file");
        this.logger = Objects.requireNonNull(logger, "logger");
        load();
    }

    @Override
    public Eligibility competitiveEligibility(UUID playerId) {
        return Eligibility.ALLOWED;
    }

    @Override
    public synchronized CompletionStage<ReserveResult> reserveRoundReward(
            String requestId, UUID organizer, long amount, String description) {
        if (amount < 0) return done(new ReserveResult(ReserveOutcome.REJECTED, "negative amount"));
        if (budgets.containsKey(requestId)) return done(new ReserveResult(ReserveOutcome.ALREADY_EXISTS, "already reserved"));
        budgets.put(requestId, amount);
        if (!saved()) {
            budgets.remove(requestId);
            return done(new ReserveResult(ReserveOutcome.UNAVAILABLE, NOT_WRITTEN));
        }
        return done(new ReserveResult(ReserveOutcome.RESERVED, "server-funded reward budget"));
    }

    @Override
    public synchronized CompletionStage<ActionResult> release(String requestId, String reason) {
        if (budgets.remove(requestId) != null) saved();
        return done(new ActionResult(true, "released"));
    }

    @Override
    public synchronized CompletionStage<PaymentResult> pay(
            String requestId, String paymentId, UUID recipient, long amount, String description) {
        if (payments.contains(paymentId)) return done(new PaymentResult(PaymentOutcome.ALREADY_PAID, "already paid"));
        if (paying.containsKey(paymentId)) return done(new PaymentResult(PaymentOutcome.UNAVAILABLE, "nobody knows whether the economy has paid"));
        Long budget = budgets.get(requestId);
        if (budget == null) return done(new PaymentResult(PaymentOutcome.REJECTED, "no reservation"));
        if (amount <= 0 || amount > budget) return done(new PaymentResult(PaymentOutcome.REJECTED, "over budget"));
        Runnable undo = () -> {
            budgets.put(requestId, budget);
            paying.remove(paymentId);
        };
        budgets.put(requestId, budget - amount);
        paying.put(paymentId, recipient + "\t" + amount);
        if (!noted()) {
            undo.run();
            return done(new PaymentResult(PaymentOutcome.UNAVAILABLE, NOT_WRITTEN));
        }
        return done(switch (move(paymentId, () -> economy.deposit(recipient, amount))) {
            case YES -> {
                paying.remove(paymentId);
                payments.add(paymentId);
                saved();
                yield new PaymentResult(PaymentOutcome.PAID, "paid");
            }
            case NO -> {
                undo.run();
                saved();
                yield new PaymentResult(PaymentOutcome.UNAVAILABLE, "economy deposit failed");
            }
            case UNKNOWN -> new PaymentResult(PaymentOutcome.UNAVAILABLE, "nobody knows whether the economy has paid");
        });
    }

    @Override
    public synchronized CompletionStage<StakeResult> freezeStake(String requestId, String stakeId, String operationId,
                                                                 UUID player, long amount, String description) {
        Hold existing = holds.get(stakeId);
        if (existing != null && existing.state() == HoldState.FREEZING && existing.lockOperation().equals(operationId)) return done(new StakeResult(StakeOutcome.IN_DOUBT, "was being frozen"));
        if (existing != null && existing.state() == HoldState.HELD && !existing.requestId().equals(requestId)) {
            // Whoever stakes anew has no open stake any more: an admin has closed the old one by hand.
            logger.warning("The stake of " + existing.amount() + " of " + existing.player() + " in " + existing.requestId() + " was never given back by the economy");
        } else if (existing != null && existing.state() == HoldState.HELD) {
            boolean same = existing.player().equals(player) && existing.amount() == amount;
            return done(same ? new StakeResult(StakeOutcome.ALREADY_HELD, "already held")
                    : new StakeResult(StakeOutcome.REJECTED, "stake id already holds a different stake"));
        }
        if (amount <= 0) return done(new StakeResult(StakeOutcome.REJECTED, "non-positive amount"));
        try {
            if (!economy.has(player, amount)) return done(new StakeResult(StakeOutcome.REJECTED, "insufficient funds"));
        } catch (RuntimeException | LinkageError error) {
            return done(new StakeResult(StakeOutcome.UNAVAILABLE, "the economy cannot tell his balance: " + error));
        }
        Hold hold = new Hold(requestId, player, amount, HoldState.FREEZING, operationId);
        holds.put(stakeId, hold);
        if (!noted()) {
            put(stakeId, existing);
            return done(new StakeResult(StakeOutcome.UNAVAILABLE, NOT_WRITTEN));
        }
        Moved moved = move(operationId, () -> economy.withdraw(player, amount));
        if (moved == Moved.UNKNOWN) return done(new StakeResult(StakeOutcome.IN_DOUBT, "nobody knows whether the economy has taken it"));
        put(stakeId, moved == Moved.YES ? hold.as(HoldState.HELD) : existing);
        saved();
        return done(moved == Moved.YES ? new StakeResult(StakeOutcome.HELD, "held")
                : new StakeResult(StakeOutcome.REJECTED, "withdraw failed"));
    }

    private void put(String stakeId, Hold hold) {
        if (hold == null) holds.remove(stakeId);
        else holds.put(stakeId, hold);
    }

    @Override
    public synchronized CompletionStage<StakeResult> refundStake(String requestId, String stakeId, String operationId,
                                                                 String description) {
        if (operations.contains(operationId)) return done(new StakeResult(StakeOutcome.ALREADY_REFUNDED, "already refunded"));
        Hold hold = holds.get(stakeId);
        if (hold != null && (hold.state() == HoldState.FREEZING || hold.state() == HoldState.REFUNDING)) {
            return done(new StakeResult(StakeOutcome.IN_DOUBT, "was " + hold.state() + " before"));
        }
        if (hold == null || hold.state() != HoldState.HELD) return done(new StakeResult(StakeOutcome.NOT_FOUND, "no held stake"));
        holds.put(stakeId, hold.as(HoldState.REFUNDING));
        if (!noted()) {
            holds.put(stakeId, hold);
            return done(new StakeResult(StakeOutcome.UNAVAILABLE, NOT_WRITTEN));
        }
        return done(switch (move(operationId, () -> economy.deposit(hold.player(), hold.amount()))) {
            case YES -> {
                holds.put(stakeId, hold.as(HoldState.REFUNDED));
                operations.add(operationId);
                saved();
                yield new StakeResult(StakeOutcome.REFUNDED, "refunded");
            }
            case NO -> {
                holds.put(stakeId, hold);
                saved();
                yield new StakeResult(StakeOutcome.UNAVAILABLE, "economy deposit failed");
            }
            case UNKNOWN -> new StakeResult(StakeOutcome.IN_DOUBT, "nobody knows whether the economy has given it back");
        });
    }

    @Override
    public synchronized CompletionStage<StakeResult> settleStakePayout(String requestId, String operationId,
                                                                       UUID recipient, long amount, String description) {
        if (operations.contains(operationId)) return done(new StakeResult(StakeOutcome.ALREADY_PAID, "already paid"));
        if (doubts.contains(operationId)) return done(new StakeResult(StakeOutcome.IN_DOUBT, "was being paid before"));
        long pot = pots.getOrDefault(requestId, 0L);
        for (Hold h : holds.values()) if (h.in(requestId)) pot += h.amount();
        // Nothing is touched by a payout that cannot be right: the stakes can still be given back.
        if (amount <= 0 || amount > pot) return done(new StakeResult(StakeOutcome.REJECTED, "payout exceeds pot"));
        holds.replaceAll((id, h) -> h.in(requestId) ? h.as(HoldState.SETTLED) : h);
        long whole = pot;
        Runnable undo = () -> {
            pots.put(requestId, whole);
            doubts.remove(operationId);
        };
        pots.put(requestId, whole - amount);
        doubts.add(operationId);
        if (!noted()) {
            undo.run();
            return done(new StakeResult(StakeOutcome.UNAVAILABLE, NOT_WRITTEN));
        }
        return done(switch (move(operationId, () -> economy.deposit(recipient, amount))) {
            case YES -> {
                doubts.remove(operationId);
                operations.add(operationId);
                saved();
                yield new StakeResult(StakeOutcome.PAID, "paid");
            }
            case NO -> {
                undo.run();
                saved();
                yield new StakeResult(StakeOutcome.UNAVAILABLE, "economy deposit failed");
            }
            case UNKNOWN -> new StakeResult(StakeOutcome.IN_DOUBT, "nobody knows whether the economy has paid");
        });
    }

    /** Whatever the economy says in the end: an error in the middle of it says nothing about the money. */
    private Moved move(String operationId, java.util.function.BooleanSupplier money) {
        try {
            return money.getAsBoolean() ? Moved.YES : Moved.NO;
        } catch (RuntimeException | LinkageError error) {
            logger.log(java.util.logging.Level.SEVERE, "The economy broke down in the middle of " + operationId
                    + "; it is not done again by itself", error);
            return Moved.UNKNOWN;
        }
    }

    // ── persistence ───────────────────────────────────────────────────────────

    private void load() {
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] f = line.split("\t", -1);
                switch (f[0]) {
                    case "B" -> budgets.put(f[1], Long.parseLong(f[2]));
                    case "P" -> payments.add(f[1]);
                    case "R" -> {
                        // The match is gone and with it the budget: nobody asks for this one again.
                        payments.add(f[1]);
                        logger.severe("Nobody knows whether the reward " + f[1] + " has arrived, the server ended in the middle of it: "
                                + f[3] + " for " + f[2] + ". Look at the balance and pay by hand if it is not there.");
                    }
                    case "O" -> operations.add(f[1]);
                    case "D" -> doubts.add(f[1]);
                    case "S" -> pots.put(f[1], Long.parseLong(f[2]));
                    case "H" -> holds.put(f[1], new Hold(f[2], UUID.fromString(f[3]), Long.parseLong(f[4]),
                            HoldState.valueOf(f[5]), f[6]));
                    default -> { }
                }
            }
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Cannot read economy ledger " + file + ": " + e.getMessage(), e);
        }
    }

    private static final String NOT_WRITTEN = "the economy ledger cannot be written";

    /** Before money moves: really on the disk, so that a power cut does not forget it either. */
    private boolean noted() { return write(true); }

    private boolean saved() { return write(false); }

    /** @return false when it could not be written; what is on the disk is then the state before */
    private boolean write(boolean force) {
        List<String> lines = new ArrayList<>();
        budgets.forEach((k, v) -> lines.add("B\t" + k + "\t" + v));
        payments.forEach(k -> lines.add("P\t" + k));
        paying.forEach((k, v) -> lines.add("R\t" + k + "\t" + v));
        operations.forEach(k -> lines.add("O\t" + k));
        doubts.forEach(k -> lines.add("D\t" + k));
        pots.forEach((k, v) -> { if (v > 0) lines.add("S\t" + k + "\t" + v); });
        holds.forEach((k, h) -> lines.add(String.join("\t", "H", k, h.requestId(), h.player().toString(),
                Long.toString(h.amount()), h.state().name(), h.lockOperation())));
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer all = ByteBuffer.wrap((String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
                while (all.hasRemaining()) out.write(all);
                if (force) out.force(true);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            if (force) cn.yaoguang.csgoarena.storage.FileStakeLedger.forceFolder(file.toAbsolutePath().getParent());
            return true;
        } catch (IOException e) {
            logger.severe("Cannot save economy ledger " + file + ": " + e);
            return false;
        }
    }

    private static <T> CompletionStage<T> done(T value) {
        return CompletableFuture.completedFuture(value);
    }
}
