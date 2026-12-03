package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.StakeEscrow;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.MarketTaxPort;
import cn.yaoguang.csgoarena.storage.FileStakeLedger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class StakeEscrowServiceTest {

    private static final Logger LOG = Logger.getLogger("test");

    @TempDir Path temp;
    private FileStakeLedger ledger;
    private FakeMarketTax tax;
    private StakeEscrowService service;
    private RoomSession session;

    @BeforeEach
    void setUp() {
        ledger = new FileStakeLedger(temp.resolve("stakes").toFile(), LOG);
        tax = new FakeMarketTax();
        service = new StakeEscrowService(ledger, tax, LOG);
        RoomDefinition def = new RoomDefinition("staked", "map", 1, 4, 5,
                RoomDefinition.GameMode.DEFUSAL, false, true, 500L);
        session = new RoomSession(UUID.randomUUID(), def);
    }

    private UUID confirmedPlayer(Team team) {
        UUID id = UUID.randomUUID();
        session.addParticipant(id, team);
        service.ensurePending(session, id);
        assertTrue(service.confirm(session, id));
        return id;
    }

    @Test
    void lockFreezesOnlyActiveCombatants() {
        UUID fighter = confirmedPlayer(Team.T);
        UUID leaver = confirmedPlayer(Team.CT);
        UUID watcher = confirmedPlayer(Team.CT);
        session.removeParticipant(leaver);          // lobby disconnect left a CONFIRMED escrow
        session.switchTeam(watcher, Team.SPECTATOR);

        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());

        assertEquals(List.of(fighter), tax.frozenPlayers);
        assertEquals(StakeEscrow.State.LOCKED, service.find(session, fighter).orElseThrow().state());
        assertTrue(service.find(session, leaver).isEmpty(), "stray escrow is refunded, not frozen");
        assertTrue(service.find(session, watcher).isEmpty(), "spectator escrow is refunded, not frozen");
    }

    @Test
    void freezeThatLandsAfterCancelIsReleased() {
        UUID player = confirmedPlayer(Team.T);
        CompletableFuture<MarketTaxPort.StakeResult> pending = new CompletableFuture<>();
        tax.nextFreeze = pending;

        var lock = service.lockAll(session, "m1").toCompletableFuture();
        // Room closes while the freeze is in flight: the CONFIRMED escrow is voided locally.
        service.refundAll(session.id(), "room-closed").toCompletableFuture().join();
        pending.complete(new MarketTaxPort.StakeResult(MarketTaxPort.StakeOutcome.HELD, "ok"));

        assertFalse(lock.join());
        assertEquals(1, tax.refundOps.size(), "the held money must be given back");
        assertTrue(service.find(session, player).isEmpty());
    }

    @Test
    void refundOperationIdIsUniquePerMatch() {
        UUID player = confirmedPlayer(Team.T);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        service.refundAll(session.id(), "tie").toCompletableFuture().join();

        service.ensurePending(session, player);
        assertTrue(service.confirm(session, player));
        assertTrue(service.lockAll(session, "m2").toCompletableFuture().join());
        service.refundAll(session.id(), "tie").toCompletableFuture().join();

        assertEquals(2, tax.refundOps.size());
        assertNotEquals(tax.refundOps.get(0), tax.refundOps.get(1),
                "a second match's refund must not replay the first one's key");
    }

    @Test
    void settlementPaysWholePotToWinners() {
        UUID winner = confirmedPlayer(Team.T);
        confirmedPlayer(Team.CT);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        Map<UUID, Team> teams = new java.util.HashMap<>();
        session.participants().forEach((id, p) -> teams.put(id, p.team()));

        service.settleAll(session, "m1", Team.T, teams).toCompletableFuture().join();

        assertEquals(Map.of(winner, 1000L), tax.payouts);
        assertTrue(service.escrowsOf(session.id()).isEmpty());
    }

    private static final class FakeMarketTax implements MarketTaxPort {
        final List<UUID> frozenPlayers = new ArrayList<>();
        final List<String> refundOps = new ArrayList<>();
        final Map<UUID, Long> payouts = new java.util.HashMap<>();
        CompletableFuture<StakeResult> nextFreeze;

        @Override public Eligibility competitiveEligibility(UUID playerId) { return Eligibility.ALLOWED; }

        @Override
        public CompletionStage<ReserveResult> reserveRoundReward(String requestId, UUID organizer, long amount, String d) {
            return CompletableFuture.completedFuture(new ReserveResult(ReserveOutcome.RESERVED, ""));
        }

        @Override
        public CompletionStage<ActionResult> release(String requestId, String reason) {
            return CompletableFuture.completedFuture(new ActionResult(true, ""));
        }

        @Override
        public CompletionStage<PaymentResult> pay(String r, String p, UUID recipient, long amount, String d) {
            return CompletableFuture.completedFuture(new PaymentResult(PaymentOutcome.PAID, ""));
        }

        @Override
        public CompletionStage<StakeResult> freezeStake(String requestId, String stakeId, String operationId,
                                                        UUID player, long amount, String description) {
            frozenPlayers.add(player);
            if (nextFreeze != null) {
                var f = nextFreeze;
                nextFreeze = null;
                return f;
            }
            return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.HELD, ""));
        }

        @Override
        public CompletionStage<StakeResult> refundStake(String requestId, String stakeId, String operationId,
                                                        String description) {
            refundOps.add(operationId);
            return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.REFUNDED, ""));
        }

        @Override
        public CompletionStage<StakeResult> settleStakePayout(String requestId, String operationId,
                                                              UUID recipient, long amount, String description) {
            payouts.merge(recipient, amount, Long::sum);
            return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.PAID, ""));
        }
    }
}
