package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.MarketTaxPort;
import cn.yaoguang.markettax.api.AltEligibilityApi;
import cn.yaoguang.markettax.api.PlayerStakeApi;
import cn.yaoguang.markettax.api.TreasuryActivityApi;
import org.bukkit.plugin.ServicesManager;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Only loaded when YG-MarketTax is enabled. Keep all markettax types in this file.
 */
public final class ServicesMarketTaxBridge implements MarketTaxPort {
    private final ServicesManager services;

    public ServicesMarketTaxBridge(ServicesManager services) {
        this.services = Objects.requireNonNull(services, "services");
    }

    @Override
    public Eligibility competitiveEligibility(UUID playerId) {
        AltEligibilityApi service = services.load(AltEligibilityApi.class);
        if (service == null) return Eligibility.SERVICE_UNAVAILABLE;
        try {
            return service.canJoinCompetitive(playerId) ? Eligibility.ALLOWED : Eligibility.DENIED;
        } catch (RuntimeException e) {
            return Eligibility.FAILED;
        }
    }

    @Override
    public CompletionStage<ReserveResult> reserveRoundReward(
            String requestId, UUID organizer, long amount, String description) {
        TreasuryActivityApi service = services.load(TreasuryActivityApi.class);
        if (service == null) {
            return CompletableFuture.completedFuture(new ReserveResult(ReserveOutcome.UNAVAILABLE, "treasury missing"));
        }
        return service.reserve(requestId, organizer, amount, description)
                .thenApply(result -> new ReserveResult(mapReserve(result.outcome()), result.message()));
    }

    @Override
    public CompletionStage<ActionResult> release(String requestId, String reason) {
        TreasuryActivityApi service = services.load(TreasuryActivityApi.class);
        if (service == null) {
            return CompletableFuture.completedFuture(new ActionResult(false, "treasury missing"));
        }
        return service.release(requestId, reason)
                .thenApply(result -> new ActionResult(
                        result.outcome() == TreasuryActivityApi.ActionOutcome.RELEASED
                                || result.outcome() == TreasuryActivityApi.ActionOutcome.ALREADY_RELEASED
                                || result.outcome() == TreasuryActivityApi.ActionOutcome.ALREADY_SETTLED,
                        result.message()));
    }

    @Override
    public CompletionStage<PaymentResult> pay(
            String requestId, String paymentId, UUID recipient, long amount, String description) {
        TreasuryActivityApi service = services.load(TreasuryActivityApi.class);
        if (service == null) {
            return CompletableFuture.completedFuture(new PaymentResult(PaymentOutcome.UNAVAILABLE, "treasury missing"));
        }
        return service.payReservedTaxFree(requestId, paymentId, recipient, amount, description)
                .thenApply(result -> new PaymentResult(mapPay(result.outcome()), result.message()));
    }

    @Override
    public CompletionStage<StakeResult> freezeStake(String requestId, String stakeId, String operationId,
                                                    UUID player, long amount, String description) {
        PlayerStakeApi service = services.load(PlayerStakeApi.class);
        if (service == null) {
            return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.UNAVAILABLE, "stake api missing"));
        }
        return service.freeze(requestId, stakeId, operationId, player, amount, description)
                .thenApply(result -> new StakeResult(mapStake(result.outcome()), result.message()));
    }

    @Override
    public CompletionStage<StakeResult> refundStake(String requestId, String stakeId, String operationId,
                                                    String description) {
        PlayerStakeApi service = services.load(PlayerStakeApi.class);
        if (service == null) {
            return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.UNAVAILABLE, "stake api missing"));
        }
        return service.refund(requestId, stakeId, operationId, description)
                .thenApply(result -> new StakeResult(mapStake(result.outcome()), result.message()));
    }

    @Override
    public CompletionStage<StakeResult> settleStakePayout(String requestId, String operationId,
                                                          UUID recipient, long amount, String description) {
        PlayerStakeApi service = services.load(PlayerStakeApi.class);
        if (service == null) {
            return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.UNAVAILABLE, "stake api missing"));
        }
        return service.settlePayout(requestId, operationId, recipient, amount, description)
                .thenApply(result -> new StakeResult(mapStake(result.outcome()), result.message()));
    }

    private static ReserveOutcome mapReserve(TreasuryActivityApi.ReserveOutcome outcome) {
        if (outcome == TreasuryActivityApi.ReserveOutcome.RESERVED) return ReserveOutcome.RESERVED;
        if (outcome == TreasuryActivityApi.ReserveOutcome.ALREADY_EXISTS) return ReserveOutcome.ALREADY_EXISTS;
        return ReserveOutcome.REJECTED;
    }

    private static PaymentOutcome mapPay(TreasuryActivityApi.PaymentOutcome outcome) {
        if (outcome == TreasuryActivityApi.PaymentOutcome.PAID) return PaymentOutcome.PAID;
        if (outcome == TreasuryActivityApi.PaymentOutcome.ALREADY_PAID) return PaymentOutcome.ALREADY_PAID;
        return PaymentOutcome.REJECTED;
    }

    private static StakeOutcome mapStake(PlayerStakeApi.Outcome outcome) {
        return switch (outcome) {
            case HELD -> StakeOutcome.HELD;
            case ALREADY_HELD -> StakeOutcome.ALREADY_HELD;
            case PAID -> StakeOutcome.PAID;
            case ALREADY_PAID -> StakeOutcome.ALREADY_PAID;
            case REFUNDED -> StakeOutcome.REFUNDED;
            case ALREADY_REFUNDED -> StakeOutcome.ALREADY_REFUNDED;
            case NOT_FOUND -> StakeOutcome.NOT_FOUND;
            default -> StakeOutcome.REJECTED;
        };
    }
}
