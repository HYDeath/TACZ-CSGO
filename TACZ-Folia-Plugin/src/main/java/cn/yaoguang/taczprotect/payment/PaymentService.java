package cn.yaoguang.taczprotect.payment;

import cn.yaoguang.taczprotect.domain.EligibilitySnapshot;
import cn.yaoguang.taczprotect.storage.StorageBackend;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public final class PaymentService {
    private final StorageBackend storage;
    private final EligibilitySnapshot eligibility;
    private final PaymentGateway gateway;
    private final Duration term;
    private final double price;
    private final Clock clock;

    public PaymentService(StorageBackend storage, EligibilitySnapshot eligibility, PaymentGateway gateway,
                          Duration term, double price, Clock clock) {
        this.storage = storage; this.eligibility = eligibility; this.gateway = gateway;
        this.term = term; this.price = price; this.clock = clock;
    }

    public Result purchase(UUID playerId, String operationKey, String kind) {
        Instant now = clock.instant();
        PaymentTransaction tx = storage.preparePayment(operationKey, playerId, kind, price, now);
        if (tx.state() == PaymentTransaction.State.APPLIED) return new Result(true, "already applied");
        if (tx.state() != PaymentTransaction.State.PREPARED) return new Result(false, "operation requires reconciliation: " + tx.state());
        if (!storage.claimPayment(operationKey, clock.instant())) {
            return new Result(false, "operation is already being processed");
        }
        PaymentGateway.PaymentResult charged;
        try {
            charged = gateway.charge(playerId, price, operationKey);
        } catch (RuntimeException chargeFailure) {
            storage.updatePayment(operationKey, PaymentTransaction.State.RECONCILE,
                    "charge outcome unknown: " + chargeFailure, clock.instant());
            return new Result(false, "payment provider failed; manual reconciliation required");
        }
        if (!charged.success()) {
            storage.updatePayment(operationKey, PaymentTransaction.State.RECONCILE,
                    "charge rejected: " + charged.message(), clock.instant());
            return new Result(false, charged.message());
        }
        storage.updatePayment(operationKey, PaymentTransaction.State.CHARGED, charged.message(), clock.instant());
        try {
            var record = storage.transactRenew(playerId, term, operationKey, clock.instant());
            eligibility.put(record);
            storage.updatePayment(operationKey, PaymentTransaction.State.APPLIED, "", clock.instant());
            return new Result(true, "Protection active until " + record.activeUntil());
        } catch (RuntimeException applyFailure) {
            PaymentGateway.PaymentResult refund = gateway.refund(playerId, price, operationKey + ":refund");
            storage.updatePayment(operationKey, refund.success() ? PaymentTransaction.State.REFUNDED : PaymentTransaction.State.RECONCILE,
                    refund.success() ? applyFailure.toString() : applyFailure + "; refund failed: " + refund.message(), clock.instant());
            return new Result(false, refund.success() ? "storage failed; payment refunded" : "storage failed; manual reconciliation required");
        }
    }

    public int recover() {
        int reconcile = 0;
        for (PaymentTransaction tx : storage.findRecoverablePayments()) {
            var record = storage.find(tx.playerId());
            if (record.isPresent() && Objects.equals(record.get().idempotencyKey(), tx.operationKey())) {
                eligibility.put(record.get());
                storage.updatePayment(tx.operationKey(), PaymentTransaction.State.APPLIED, "recovered applied entitlement", clock.instant());
                continue;
            }
            if (tx.state() == PaymentTransaction.State.CHARGED) {
                try {
                    var applied = storage.transactRenew(tx.playerId(), term, tx.operationKey(), clock.instant());
                    eligibility.put(applied);
                    storage.updatePayment(tx.operationKey(), PaymentTransaction.State.APPLIED, "recovered charged entitlement", clock.instant());
                    continue;
                } catch (RuntimeException recoveryFailure) {
                    storage.updatePayment(tx.operationKey(), PaymentTransaction.State.RECONCILE,
                            "charged entitlement recovery failed: " + recoveryFailure, clock.instant());
                }
            } else if (tx.state() != PaymentTransaction.State.RECONCILE) {
                storage.updatePayment(tx.operationKey(), PaymentTransaction.State.RECONCILE,
                        "payment outcome cannot be proven after restart: " + tx.state(), clock.instant());
            }
            reconcile++;
        }
        return reconcile;
    }

    public static String manualOperationKey(UUID playerId, String requestId) {
        return "protect:manual:" + playerId + ":" + requestId;
    }

    public static String renewalOperationKey(UUID playerId, Instant previousExpiry) {
        return "protect:auto:" + playerId + ":" + previousExpiry.toEpochMilli();
    }

    public record Result(boolean success, String message) { }
}
