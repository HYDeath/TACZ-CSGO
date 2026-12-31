package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.MarketTaxPort;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Used when no economy plugin is available: official matches still start, but they pay no
 * money rewards, and stake matches stay disabled.
 */
public final class NoRewardMarketTaxPort implements MarketTaxPort {
    @Override
    public boolean supportsStakes() {
        return false;
    }

    @Override
    public Eligibility competitiveEligibility(UUID playerId) {
        return Eligibility.ALLOWED;
    }

    @Override
    public CompletionStage<ReserveResult> reserveRoundReward(String requestId, UUID organizer, long amount, String description) {
        return CompletableFuture.completedFuture(new ReserveResult(ReserveOutcome.RESERVED, "rewards disabled"));
    }

    @Override
    public CompletionStage<ActionResult> release(String requestId, String reason) {
        return CompletableFuture.completedFuture(new ActionResult(true, "rewards disabled"));
    }

    @Override
    public CompletionStage<PaymentResult> pay(String requestId, String paymentId, UUID recipient, long amount, String description) {
        return CompletableFuture.completedFuture(new PaymentResult(PaymentOutcome.PAID, "rewards disabled"));
    }

    @Override
    public CompletionStage<StakeResult> freezeStake(String requestId, String stakeId, String operationId, UUID player, long amount, String description) {
        return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.UNAVAILABLE, "no economy plugin"));
    }

    /** Not "no such stake": it was held by an economy plugin that is missing now, and is paid back when that is there again. */
    @Override
    public CompletionStage<StakeResult> refundStake(String requestId, String stakeId, String operationId, String description) {
        return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.UNAVAILABLE, "no economy plugin"));
    }

    @Override
    public CompletionStage<StakeResult> settleStakePayout(String requestId, String operationId, UUID recipient, long amount, String description) {
        return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.UNAVAILABLE, "no economy plugin"));
    }
}
