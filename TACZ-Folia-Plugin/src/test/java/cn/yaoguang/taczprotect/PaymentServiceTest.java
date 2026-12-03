package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.domain.EligibilitySnapshot;
import cn.yaoguang.taczprotect.domain.GunEligibilityRecord;
import cn.yaoguang.taczprotect.payment.PaymentGateway;
import cn.yaoguang.taczprotect.payment.PaymentService;
import cn.yaoguang.taczprotect.payment.PaymentTransaction;
import cn.yaoguang.taczprotect.payment.PaymentTransaction.State;
import cn.yaoguang.taczprotect.storage.SqliteStorageBackend;
import cn.yaoguang.taczprotect.storage.StorageBackend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class PaymentServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration TERM = Duration.ofDays(30);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    @TempDir Path temp;

    static final class FakeGateway implements PaymentGateway {
        double balance;
        int charges;
        int refunds;
        boolean refundThrows;
        FakeGateway(double balance) { this.balance = balance; }
        @Override public String name() { return "fake"; }
        @Override public boolean available() { return true; }
        @Override public PaymentResult charge(UUID player, double amount, String key) {
            charges++;
            if (balance < amount) return new PaymentResult(false, "insufficient funds");
            balance -= amount;
            return new PaymentResult(true, "");
        }
        @Override public PaymentResult refund(UUID player, double amount, String key) {
            refunds++;
            if (refundThrows) throw new IllegalStateException("economy offline");
            balance += amount;
            return new PaymentResult(true, "");
        }
    }

    private SqliteStorageBackend storage() {
        var storage = new SqliteStorageBackend(temp.resolve("p.db"));
        storage.initialize();
        return storage;
    }

    /** Wraps a backend so that calls matching {@code fail} throw. */
    private static StorageBackend failing(StorageBackend delegate, Predicate<Object[]> fail, String method) {
        return (StorageBackend) Proxy.newProxyInstance(StorageBackend.class.getClassLoader(), new Class<?>[]{StorageBackend.class},
                (proxy, m, args) -> {
                    if (m.getName().equals(method) && fail.test(args)) throw new IllegalStateException("injected " + method);
                    try { return m.invoke(delegate, args); }
                    catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
                });
    }

    @Test
    void rejectedChargeIsRetryableAndNotAReconciliationCase() {
        var storage = storage();
        var gateway = new FakeGateway(50);
        var payments = new PaymentService(storage, new EligibilitySnapshot(), gateway, TERM, 100, clock);
        UUID id = UUID.randomUUID();
        String key = PaymentService.renewalOperationKey(id, NOW);

        assertFalse(payments.purchase(id, key, "AUTO_RENEW").success());
        assertEquals(State.FAILED, storage.findPayment(key).orElseThrow().state());
        assertEquals(0, payments.recover());

        gateway.balance = 150; // the player earns money; the next auto-renew run retries the same key
        assertTrue(payments.purchase(id, key, "AUTO_RENEW").success());
        assertEquals(State.APPLIED, storage.findPayment(key).orElseThrow().state());
        assertEquals(50, gateway.balance);
        assertEquals(NOW.plus(TERM), storage.find(id).orElseThrow().activeUntil());
    }

    @Test
    void ledgerFailureAfterGrantDoesNotRefund() {
        var real = storage();
        var storage = failing(real, args -> args[1] == State.APPLIED, "updatePayment");
        var gateway = new FakeGateway(100);
        var snapshot = new EligibilitySnapshot();
        var payments = new PaymentService(storage, snapshot, gateway, TERM, 100, clock);
        UUID id = UUID.randomUUID();
        String key = PaymentService.manualOperationKey(id, "a");

        assertTrue(payments.purchase(id, key, "BUY").success());
        assertEquals(0, gateway.refunds, "entitlement was committed, refunding would grant for free");
        assertEquals(0, gateway.balance);
        assertTrue(snapshot.isActive(id, NOW));
        assertEquals(State.CHARGED, real.findPayment(key).orElseThrow().state());

        var restarted = new PaymentService(real, new EligibilitySnapshot(), gateway, TERM, 100, clock);
        assertEquals(0, restarted.recover());
        assertEquals(State.APPLIED, real.findPayment(key).orElseThrow().state());
        assertEquals(NOW.plus(TERM), real.find(id).orElseThrow().activeUntil(), "recovery must not grant twice");
    }

    @Test
    void applyFailureRefundsAndRefundCrashIsReconciled() {
        var real = storage();
        var storage = failing(real, args -> true, "transactRenew");
        var gateway = new FakeGateway(200);
        var payments = new PaymentService(storage, new EligibilitySnapshot(), gateway, TERM, 100, clock);
        UUID id = UUID.randomUUID();

        assertFalse(payments.purchase(id, "k1", "BUY").success());
        assertEquals(State.REFUNDED, real.findPayment("k1").orElseThrow().state());
        assertEquals(200, gateway.balance);

        gateway.refundThrows = true;
        assertFalse(payments.purchase(id, "k2", "BUY").success());
        assertEquals(State.RECONCILE, real.findPayment("k2").orElseThrow().state());
        assertTrue(real.find(id).isEmpty());
    }

    @Test
    void freeProtectionNeverCallsTheGateway() {
        var storage = storage();
        var gateway = new FakeGateway(0);
        var payments = new PaymentService(storage, new EligibilitySnapshot(), gateway, TERM, 0, clock);
        UUID id = UUID.randomUUID();
        assertTrue(payments.purchase(id, "free", "BUY").success());
        assertEquals(0, gateway.charges);
    }

    @Test
    void unclaimedOperationIsNotReportedForReconciliation() {
        var storage = storage();
        UUID id = UUID.randomUUID();
        storage.preparePayment("crashed-before-claim", id, "BUY", 100, NOW);
        var payments = new PaymentService(storage, new EligibilitySnapshot(), new FakeGateway(0), TERM, 100, clock);
        assertEquals(0, payments.recover());
        assertEquals(State.FAILED, storage.findPayment("crashed-before-claim").orElseThrow().state());

        storage.preparePayment("in-flight", id, "BUY", 100, NOW);
        assertTrue(storage.claimPayment("in-flight", NOW));
        assertEquals(1, payments.recover());
        assertEquals(State.RECONCILE, storage.findPayment("in-flight").orElseThrow().state());
    }

    @Test
    void appliedOperationIsNotChargedAgain() {
        var storage = storage();
        var gateway = new FakeGateway(1000);
        var payments = new PaymentService(storage, new EligibilitySnapshot(), gateway, TERM, 100, clock);
        UUID id = UUID.randomUUID();
        assertTrue(payments.purchase(id, "once", "BUY").success());
        assertTrue(payments.purchase(id, "once", "BUY").success());
        assertEquals(1, gateway.charges);
        GunEligibilityRecord record = storage.find(id).orElseThrow();
        assertEquals(NOW.plus(TERM), record.activeUntil());
        assertEquals(PaymentTransaction.State.APPLIED, storage.findPayment("once").orElseThrow().state());
    }
}
