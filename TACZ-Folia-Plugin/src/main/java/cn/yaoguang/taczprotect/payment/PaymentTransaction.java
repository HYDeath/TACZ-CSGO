package cn.yaoguang.taczprotect.payment;

import java.time.Instant;
import java.util.UUID;

public record PaymentTransaction(
        String operationKey,
        UUID playerId,
        String kind,
        double amount,
        State state,
        String detail,
        Instant updatedAt
) {
    public enum State { PREPARED, PROCESSING, CHARGED, APPLIED, FAILED, REFUNDED, RECONCILE }
}
