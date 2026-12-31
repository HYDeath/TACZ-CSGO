package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.EconomyGateway;
import cn.yaoguang.csgoarena.port.MarketTaxPort.PaymentOutcome;
import cn.yaoguang.csgoarena.port.MarketTaxPort.ReserveOutcome;
import cn.yaoguang.csgoarena.port.MarketTaxPort.StakeOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VaultMarketTaxPortTest {
    static final class FakeEconomy implements EconomyGateway {
        final Map<UUID, Long> balances = new HashMap<>();
        boolean failDeposits;
        /** What happens while the money moves. */
        Runnable during = () -> {};

        long balance(UUID id) { return balances.getOrDefault(id, 0L); }

        @Override public boolean has(UUID p, long a) { return balance(p) >= a; }

        @Override public boolean withdraw(UUID p, long a) {
            if (balance(p) < a) return false;
            balances.put(p, balance(p) - a);
            during.run();
            return true;
        }

        @Override public boolean deposit(UUID p, long a) {
            if (failDeposits) return false;
            balances.put(p, balance(p) + a);
            during.run();
            return true;
        }
    }

    @TempDir Path dir;
    final FakeEconomy eco = new FakeEconomy();
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    final Logger log = Logger.getLogger("test");

    VaultMarketTaxPort port() { return new VaultMarketTaxPort(eco, dir.resolve("ledger.tsv"), log); }

    static <T> T get(java.util.concurrent.CompletionStage<T> s) { return s.toCompletableFuture().join(); }

    @Test
    void rewardsAreBoundedByBudgetAndIdempotent() {
        var p = port();
        assertEquals(ReserveOutcome.RESERVED, get(p.reserveRoundReward("r1", a, 100, "")).outcome());
        assertEquals(ReserveOutcome.ALREADY_EXISTS, get(p.reserveRoundReward("r1", a, 100, "")).outcome());
        assertEquals(PaymentOutcome.PAID, get(p.pay("r1", "p1", a, 60, "")).outcome());
        assertEquals(PaymentOutcome.ALREADY_PAID, get(p.pay("r1", "p1", a, 60, "")).outcome());
        assertEquals(PaymentOutcome.REJECTED, get(p.pay("r1", "p2", b, 60, "")).outcome());
        assertEquals(60, eco.balance(a));
        get(p.release("r1", ""));
        assertEquals(PaymentOutcome.REJECTED, get(p.pay("r1", "p3", b, 1, "")).outcome());
    }

    @Test
    void freezeRefundRoundTripsAndSurvivesRestart() {
        eco.balances.put(a, 50L);
        var p = port();
        assertEquals(StakeOutcome.REJECTED, get(p.freezeStake("q", "s1", "lock", a, 80, "")).outcome());
        assertEquals(StakeOutcome.HELD, get(p.freezeStake("q", "s1", "lock", a, 30, "")).outcome());
        assertEquals(StakeOutcome.ALREADY_HELD, get(p.freezeStake("q", "s1", "lock", a, 30, "")).outcome());
        assertEquals(20, eco.balance(a));
        var restarted = port();
        assertEquals(StakeOutcome.REFUNDED, get(restarted.refundStake("q", "s1", "ref", "")).outcome());
        assertEquals(StakeOutcome.ALREADY_REFUNDED, get(restarted.refundStake("q", "s1", "ref", "")).outcome());
        assertEquals(StakeOutcome.NOT_FOUND, get(restarted.refundStake("q", "s1", "ref2", "")).outcome());
        assertEquals(50, eco.balance(a));
    }

    @Test
    void payoutsComeFromThePotOnlyOnce() {
        eco.balances.put(a, 100L);
        eco.balances.put(b, 100L);
        var p = port();
        get(p.freezeStake("m", "sa", "la", a, 100, ""));
        get(p.freezeStake("m", "sb", "lb", b, 100, ""));
        assertEquals(StakeOutcome.PAID, get(p.settleStakePayout("m", "pay-a", a, 200, "")).outcome());
        assertEquals(StakeOutcome.ALREADY_PAID, get(p.settleStakePayout("m", "pay-a", a, 200, "")).outcome());
        assertEquals(StakeOutcome.REJECTED, get(p.settleStakePayout("m", "pay-b", b, 1, "")).outcome());
        assertEquals(StakeOutcome.NOT_FOUND, get(p.refundStake("m", "sb", "rb", "")).outcome());
        assertEquals(200, eco.balance(a));
        assertEquals(0, eco.balance(b));
    }

    /** As if the server died there: the next one only knows what was on the disk at that moment. */
    private void dieWhileTheMoneyMoves() {
        eco.during = () -> {
            try {
                java.nio.file.Files.copy(dir.resolve("ledger.tsv"), dir.resolve("then.tsv"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.io.IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        };
    }

    private VaultMarketTaxPort afterwards() {
        eco.during = () -> {};
        return new VaultMarketTaxPort(eco, dir.resolve("then.tsv"), log);
    }

    private VaultMarketTaxPort twoStakes() {
        eco.balances.put(a, 100L);
        eco.balances.put(b, 100L);
        var p = port();
        get(p.freezeStake("m", "sa", "la", a, 100, ""));
        get(p.freezeStake("m", "sb", "lb", b, 100, ""));
        return p;
    }

    /** From here on nothing can be written: the folder the ledger wants is a file. */
    private VaultMarketTaxPort onAFullDisk() throws java.io.IOException {
        java.nio.file.Files.writeString(dir.resolve("full"), "");
        return new VaultMarketTaxPort(eco, dir.resolve("full").resolve("ledger.tsv"), log);
    }

    @Test
    void aWinIsNotPaidTwiceWhenTheServerDiesAfterThePayment() {
        var p = twoStakes();
        dieWhileTheMoneyMoves();
        assertEquals(StakeOutcome.PAID, get(p.settleStakePayout("m", "pay-a", a, 150, "")).outcome());
        var next = afterwards();
        assertEquals(StakeOutcome.IN_DOUBT, get(next.settleStakePayout("m", "pay-a", a, 150, "")).outcome());
        assertEquals(150, eco.balance(a));
        assertEquals(StakeOutcome.PAID, get(next.settleStakePayout("m", "pay-b", b, 50, "")).outcome(), "the others still get theirs");
        assertEquals(StakeOutcome.REJECTED, get(next.settleStakePayout("m", "pay-c", b, 1, "")).outcome(), "and no more than the pot");
        assertEquals(StakeOutcome.IN_DOUBT, get(new VaultMarketTaxPort(eco, dir.resolve("then.tsv"), log)
                .settleStakePayout("m", "pay-a", a, 150, "")).outcome(), "also after another start");
    }

    @Test
    void aRewardIsNotPaidTwiceAndTheLogTellsWhatWasInDoubt() {
        var p = port();
        get(p.reserveRoundReward("r", a, 100, ""));
        dieWhileTheMoneyMoves();
        assertEquals(PaymentOutcome.PAID, get(p.pay("r", "reward-a", a, 60, "")).outcome());
        var told = new java.util.ArrayList<String>();
        var listener = new java.util.logging.Handler() {
            @Override public void publish(java.util.logging.LogRecord record) { told.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(listener);
        var next = afterwards();
        log.removeHandler(listener);
        assertEquals(PaymentOutcome.ALREADY_PAID, get(next.pay("r", "reward-a", a, 60, "")).outcome());
        assertEquals(60, eco.balance(a));
        assertEquals(1, told.stream().filter(line -> line.contains("60 for " + a)).count(), "who and how much");
    }

    @Test
    void anEconomyThatBreaksDownInAFreezeOrARewardIsNotAskedAgain() {
        eco.balances.put(a, 100L);
        var p = port();
        get(p.reserveRoundReward("r", a, 100, ""));
        eco.during = () -> { throw new NoClassDefFoundError("exchanged while it ran"); };
        assertEquals(StakeOutcome.IN_DOUBT, get(p.freezeStake("m", "sa", "la", a, 100, "")).outcome());
        assertEquals(PaymentOutcome.UNAVAILABLE, get(p.pay("r", "reward-b", b, 60, "")).outcome());
        eco.during = () -> {};
        assertEquals(StakeOutcome.IN_DOUBT, get(p.freezeStake("m", "sa", "la", a, 100, "")).outcome());
        assertEquals(PaymentOutcome.UNAVAILABLE, get(p.pay("r", "reward-b", b, 60, "")).outcome());
        assertEquals(60, eco.balance(a) + eco.balance(b));
    }

    @Test
    void aStakeIsNotGivenBackTwiceWhenTheServerDiesAfterIt() {
        var p = twoStakes();
        dieWhileTheMoneyMoves();
        assertEquals(StakeOutcome.REFUNDED, get(p.refundStake("m", "sa", "ra", "")).outcome());
        assertEquals(StakeOutcome.IN_DOUBT, get(afterwards().refundStake("m", "sa", "ra", "")).outcome());
        assertEquals(100, eco.balance(a));
    }

    @Test
    void aStakeThatWasBeingTakenIsNotGivenBackUnseen() {
        eco.balances.put(a, 100L);
        var p = port();
        dieWhileTheMoneyMoves();
        assertEquals(StakeOutcome.HELD, get(p.freezeStake("m", "sa", "la", a, 100, "")).outcome());
        var next = afterwards();
        assertEquals(StakeOutcome.IN_DOUBT, get(next.freezeStake("m", "sa", "la", a, 100, "")).outcome());
        assertEquals(StakeOutcome.IN_DOUBT, get(next.refundStake("m", "sa", "ra", "")).outcome());
        assertEquals(StakeOutcome.REJECTED, get(next.settleStakePayout("m", "pay", b, 100, "")).outcome(), "nor is it anybody's win");
        assertEquals(0, eco.balance(a));
    }

    @Test
    void noMoneyMovesWhenItCannotBeWrittenDown() throws java.io.IOException {
        eco.balances.put(a, 100L);
        var p = onAFullDisk();
        assertEquals(StakeOutcome.UNAVAILABLE, get(p.freezeStake("m", "sa", "la", a, 100, "")).outcome());
        assertEquals(ReserveOutcome.UNAVAILABLE, get(p.reserveRoundReward("r", a, 100, "")).outcome());
        assertEquals(100, eco.balance(a));

        java.nio.file.Files.delete(dir.resolve("full"));
        get(p.freezeStake("m", "sa", "la", a, 100, ""));
        get(p.reserveRoundReward("r", a, 100, ""));
        java.nio.file.Files.move(dir.resolve("full"), dir.resolve("away"));
        java.nio.file.Files.writeString(dir.resolve("full"), "");
        assertEquals(StakeOutcome.UNAVAILABLE, get(p.settleStakePayout("m", "pay", b, 100, "")).outcome());
        assertEquals(PaymentOutcome.UNAVAILABLE, get(p.pay("r", "p", b, 100, "")).outcome());
        assertEquals(0, eco.balance(a) + eco.balance(b));

        java.nio.file.Files.delete(dir.resolve("full"));
        assertEquals(PaymentOutcome.PAID, get(p.pay("r", "p", b, 100, "")).outcome());
        assertEquals(StakeOutcome.PAID, get(p.settleStakePayout("m", "pay", b, 100, "")).outcome());
        assertEquals(200, eco.balance(b));
    }

    @Test
    void aPaymentThatCannotBeWrittenDownAfterwardsCountsAsPaid() throws java.io.IOException {
        var p = twoStakes();
        eco.during = () -> {
            try {
                java.nio.file.Files.copy(dir.resolve("ledger.tsv"), dir.resolve("then.tsv"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                java.nio.file.Files.createDirectory(dir.resolve("ledger.tsv.tmp"));
            } catch (java.io.IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        };
        assertEquals(StakeOutcome.PAID, get(p.settleStakePayout("m", "pay-a", a, 200, "")).outcome());
        assertEquals(StakeOutcome.ALREADY_PAID, get(p.settleStakePayout("m", "pay-a", a, 200, "")).outcome());
        assertEquals(StakeOutcome.IN_DOUBT, get(afterwards().settleStakePayout("m", "pay-a", a, 200, "")).outcome());
        assertEquals(200, eco.balance(a));
    }

    @Test
    void anEconomyThatBreaksDownIsNotAskedAgain() {
        var p = twoStakes();
        eco.during = () -> { throw new IllegalStateException("broken"); };
        assertEquals(StakeOutcome.IN_DOUBT, get(p.refundStake("m", "sb", "rb", "")).outcome());
        assertEquals(StakeOutcome.IN_DOUBT, get(p.settleStakePayout("m", "pay-a", a, 100, "")).outcome());
        eco.during = () -> {};
        assertEquals(StakeOutcome.IN_DOUBT, get(p.settleStakePayout("m", "pay-a", a, 100, "")).outcome());
        assertEquals(StakeOutcome.IN_DOUBT, get(p.refundStake("m", "sb", "rb", "")).outcome());
        assertEquals(200, eco.balance(a) + eco.balance(b));
    }

    /** An admin has paid the old one by hand; the player stakes again in the same room. */
    @Test
    void aStakeOfAnEarlierMatchDoesNotStandInTheWay() {
        eco.balances.put(a, 100L);
        var p = port();
        assertEquals(StakeOutcome.HELD, get(p.freezeStake("m1", "sa", "l1", a, 40, "")).outcome());
        assertEquals(StakeOutcome.HELD, get(p.freezeStake("m2", "sa", "l2", a, 40, "")).outcome());
        assertEquals(StakeOutcome.REJECTED, get(p.freezeStake("m2", "sa", "l2", a, 50, "")).outcome());
        assertEquals(StakeOutcome.REFUNDED, get(p.refundStake("m2", "sa", "r2", "")).outcome());
        assertEquals(StakeOutcome.NOT_FOUND, get(p.refundStake("m1", "sa", "r1", "")).outcome());
        assertEquals(60, eco.balance(a));
    }

    @Test
    void aPayoutThatCannotBeRightTouchesNothing() {
        var p = twoStakes();
        assertEquals(StakeOutcome.REJECTED, get(p.settleStakePayout("m", "pay-a", a, -1, "")).outcome());
        assertEquals(StakeOutcome.REJECTED, get(p.settleStakePayout("m", "pay-a", a, 201, "")).outcome());
        assertEquals(StakeOutcome.REFUNDED, get(p.refundStake("m", "sa", "ra", "")).outcome());
        assertEquals(StakeOutcome.REFUNDED, get(p.refundStake("m", "sb", "rb", "")).outcome());
        assertEquals(200, eco.balance(a) + eco.balance(b));
    }

    @Test
    void failedDepositCanBeRetried() {
        eco.balances.put(a, 10L);
        var p = port();
        get(p.freezeStake("m", "sa", "la", a, 10, ""));
        eco.failDeposits = true;
        assertEquals(StakeOutcome.UNAVAILABLE, get(p.settleStakePayout("m", "pay", a, 10, "")).outcome());
        eco.failDeposits = false;
        assertEquals(StakeOutcome.PAID, get(port().settleStakePayout("m", "pay", a, 10, "")).outcome());
        assertEquals(10, eco.balance(a));
    }
}
