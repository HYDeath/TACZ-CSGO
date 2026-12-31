package cn.yaoguang.csgoarena.port;

import java.util.UUID;
import java.util.concurrent.CompletionStage;

/**
 * Arena-owned money port. Implementations talk to YG-MarketTax or Vault, but this
 * type must never mention {@code cn.yaoguang.markettax} so a server without
 * that plugin can still start official (stake-0) matches.
 */
public interface MarketTaxPort {
    enum Eligibility { ALLOWED, DENIED, SERVICE_UNAVAILABLE, FAILED }

    enum ReserveOutcome { RESERVED, ALREADY_EXISTS, REJECTED, UNAVAILABLE }

    enum PaymentOutcome { PAID, ALREADY_PAID, REJECTED, UNAVAILABLE }

    enum StakeOutcome {
        HELD, ALREADY_HELD, PAID, ALREADY_PAID, REFUNDED, ALREADY_REFUNDED,
        NOT_FOUND, REJECTED, UNAVAILABLE,
        /** The money may have moved or not: it is never moved again by itself, a person has to look. */
        IN_DOUBT
    }

    record ReserveResult(ReserveOutcome outcome, String message) {}

    record ActionResult(boolean ok, String message) {}

    record PaymentResult(PaymentOutcome outcome, String message) {}

    record StakeResult(StakeOutcome outcome, String message) {}

    /** False when this economy cannot hold player stakes (stake rooms then refuse to start). */
    default boolean supportsStakes() {
        return true;
    }

    Eligibility competitiveEligibility(UUID playerId);

    CompletionStage<ReserveResult> reserveRoundReward(
            String requestId, UUID organizer, long amount, String description);

    CompletionStage<ActionResult> release(String requestId, String reason);

    CompletionStage<PaymentResult> pay(
            String requestId, String paymentId, UUID recipient, long amount, String description);

    CompletionStage<StakeResult> freezeStake(String requestId, String stakeId, String operationId,
                                             UUID player, long amount, String description);

    CompletionStage<StakeResult> refundStake(String requestId, String stakeId, String operationId,
                                             String description);

    CompletionStage<StakeResult> settleStakePayout(String requestId, String operationId,
                                                   UUID recipient, long amount, String description);
}
