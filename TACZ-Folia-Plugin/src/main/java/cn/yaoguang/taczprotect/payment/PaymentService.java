package cn.yaoguang.taczprotect.payment;

import cn.yaoguang.taczprotect.domain.EligibilitySnapshot;
import cn.yaoguang.taczprotect.domain.GunEligibilityRecord;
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
        // FAILED means the provider definitively rejected the charge (nothing was taken), so the
        // same operation key may be retried, e.g. by auto-renew once the player has funds again.
        if (tx.state() != PaymentTransaction.State.PREPARED && tx.state() != PaymentTransaction.State.FAILED) {
            return new Result(false, "operation requires reconciliation: " + tx.state());
        }
        if (!storage.claimPayment(operationKey, clock.instant())) {
            return new Result(false, "operation is already being processed");
        }
        PaymentGateway.PaymentResult charged;
        try {
            charged = price == 0 ? new PaymentGateway.PaymentResult(true, "free") : gateway.charge(playerId, price, operationKey);
        } catch (RuntimeException chargeFailure) {
            storage.updatePayment(operationKey, PaymentTransaction.State.RECONCILE,
                    "charge outcome unknown: " + chargeFailure, clock.instant());
            return new Result(false, "payment provider failed; manual reconciliation required");
        }
        if (!charged.success()) {
            storage.updatePayment(operationKey, PaymentTransaction.State.FAILED,
                    "charge rejected: " + charged.message(), clock.instant());
            return new Result(false, charged.message() == null || charged.message().isBlank() ? "payment rejected" : charged.message());
        }
        storage.updatePayment(operationKey, PaymentTransaction.State.CHARGED, charged.message(), clock.instant());
        GunEligibilityRecord record;
        try {
            record = eligibility.write(() -> storage.transactRenew(playerId, term, operationKey, clock.instant()));
        } catch (RuntimeException applyFailure) {
            return refundAfterApplyFailure(playerId, operationKey, applyFailure);
        }
        // The entitlement is committed from here on. A failure to mark the ledger APPLIED must not
        // refund (that would grant without charge); the row stays CHARGED and recover() settles it.
        try {
            storage.updatePayment(operationKey, PaymentTransaction.State.APPLIED, "", clock.instant());
        } catch (RuntimeException ledgerFailure) {
            // Entitlement granted; ledger will be reconciled at next start.
        }
        return new Result(true, "Protection active until " + record.activeUntil());
    }

    private Result refundAfterApplyFailure(UUID playerId, String operationKey, RuntimeException applyFailure) {
        PaymentGateway.PaymentResult refund;
        try {
            refund = price == 0 ? new PaymentGateway.PaymentResult(true, "free")
                    : gateway.refund(playerId, price, operationKey + ":refund");
        } catch (RuntimeException refundFailure) {
            refund = new PaymentGateway.PaymentResult(false, "refund outcome unknown: " + refundFailure);
        }
        storage.updatePayment(operationKey, refund.success() ? PaymentTransaction.State.REFUNDED : PaymentTransaction.State.RECONCILE,
                refund.success() ? applyFailure.toString() : applyFailure + "; refund failed: " + refund.message(), clock.instant());
        return new Result(false, refund.success() ? "storage failed; payment refunded" : "storage failed; manual reconciliation required");
    }

    public int recover() {
        int reconcile = 0;
        for (PaymentTransaction tx : storage.findRecoverablePayments()) {
            var record = storage.find(tx.playerId());
            if (record.isPresent() && Objects.equals(record.get().idempotencyKey(), tx.operationKey())) {
                storage.updatePayment(tx.operationKey(), PaymentTransaction.State.APPLIED, "recovered applied entitlement", clock.instant());
                continue;
            }
            if (tx.state() == PaymentTransaction.State.CHARGED) {
                try {
                    eligibility.write(() -> storage.transactRenew(tx.playerId(), term, tx.operationKey(), clock.instant()));
                    storage.updatePayment(tx.operationKey(), PaymentTransaction.State.APPLIED, "recovered charged entitlement", clock.instant());
                    continue;
                } catch (RuntimeException recoveryFailure) {
                    storage.updatePayment(tx.operationKey(), PaymentTransaction.State.RECONCILE,
                            "charged entitlement recovery failed: " + recoveryFailure, clock.instant());
                }
            } else if (tx.state() == PaymentTransaction.State.PREPARED) {
                // Never claimed, so the gateway was never called: nothing was charged.
                storage.updatePayment(tx.operationKey(), PaymentTransaction.State.FAILED,
                        "not charged before restart", clock.instant());
                continue;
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
