package cn.yaoguang.markettax.testfake;

import cn.yaoguang.markettax.api.AltEligibilityApi;
import cn.yaoguang.markettax.api.PlayerStakeApi;
import cn.yaoguang.markettax.api.TreasuryActivityApi;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * TEST SERVER ONLY. Stands in for YG-MarketTax so YG-CSGOArena can start a
 * match on a server that has no treasury: every reservation, freeze and
 * payment is answered with success and logged, and no money exists anywhere.
 * Never install this next to, or instead of, the real YG-MarketTax.
 */
public final class FakeMarketTaxPlugin extends JavaPlugin
        implements TreasuryActivityApi, PlayerStakeApi, AltEligibilityApi {

    @Override
    public void onEnable() {
        var services = getServer().getServicesManager();
        services.register(TreasuryActivityApi.class, this, this, ServicePriority.Lowest);
        services.register(PlayerStakeApi.class, this, this, ServicePriority.Lowest);
        services.register(AltEligibilityApi.class, this, this, ServicePriority.Lowest);
        getLogger().warning("FAKE treasury active: test server only, nothing here moves real currency.");
    }

    @Override
    public boolean canJoinCompetitive(UUID playerId) {
        return true;
    }

    @Override
    public CompletionStage<ReserveResult> reserve(String requestId, UUID organizer, long amount, String description) {
        getLogger().info("[fake] reserve " + requestId + " amount=" + amount + " (" + description + ")");
        return CompletableFuture.completedFuture(new ReserveResult(ReserveOutcome.RESERVED, "fake"));
    }

    @Override
    public CompletionStage<ActionResult> release(String requestId, String reason) {
        getLogger().info("[fake] release " + requestId + " (" + reason + ")");
        return CompletableFuture.completedFuture(new ActionResult(ActionOutcome.RELEASED, "fake"));
    }

    @Override
    public CompletionStage<PaymentResult> payReservedTaxFree(String requestId, String paymentId, UUID recipient,
                                                             long amount, String description) {
        getLogger().info("[fake] pay " + requestId + "/" + paymentId + " to " + recipient + " amount=" + amount);
        return CompletableFuture.completedFuture(new PaymentResult(PaymentOutcome.PAID, "fake"));
    }

    @Override
    public CompletionStage<Result> freeze(String requestId, String stakeId, String operationId, UUID player,
                                          long amount, String description) {
        getLogger().info("[fake] freeze " + stakeId + " player=" + player + " amount=" + amount);
        return CompletableFuture.completedFuture(new Result(Outcome.HELD, "fake"));
    }

    @Override
    public CompletionStage<Result> refund(String requestId, String stakeId, String operationId, String description) {
        getLogger().info("[fake] refund " + stakeId);
        return CompletableFuture.completedFuture(new Result(Outcome.REFUNDED, "fake"));
    }

    @Override
    public CompletionStage<Result> settlePayout(String requestId, String operationId, UUID recipient,
                                                long amount, String description) {
        getLogger().info("[fake] payout to " + recipient + " amount=" + amount);
        return CompletableFuture.completedFuture(new Result(Outcome.PAID, "fake"));
    }
}
