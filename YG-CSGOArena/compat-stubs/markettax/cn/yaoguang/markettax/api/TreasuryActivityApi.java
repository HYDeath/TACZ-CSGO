package cn.yaoguang.markettax.api;

import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** Compile-only stand-in, see compat-stubs/README.md. */
public interface TreasuryActivityApi {
    enum ReserveOutcome { RESERVED, ALREADY_EXISTS, REJECTED }

    enum ActionOutcome { RELEASED, ALREADY_RELEASED, ALREADY_SETTLED, REJECTED }

    enum PaymentOutcome { PAID, ALREADY_PAID, REJECTED }

    record ReserveResult(ReserveOutcome outcome, String message) {}

    record ActionResult(ActionOutcome outcome, String message) {}

    record PaymentResult(PaymentOutcome outcome, String message) {}

    CompletionStage<ReserveResult> reserve(String requestId, UUID organizer, long amount, String description);

    CompletionStage<ActionResult> release(String requestId, String reason);

    CompletionStage<PaymentResult> payReservedTaxFree(String requestId, String paymentId, UUID recipient,
                                                      long amount, String description);
}
