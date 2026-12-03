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

        long balance(UUID id) { return balances.getOrDefault(id, 0L); }

        @Override public boolean has(UUID p, long a) { return balance(p) >= a; }

        @Override public boolean withdraw(UUID p, long a) {
            if (balance(p) < a) return false;
            balances.put(p, balance(p) - a);
            return true;
        }

        @Override public boolean deposit(UUID p, long a) {
            if (failDeposits) return false;
            balances.put(p, balance(p) + a);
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
