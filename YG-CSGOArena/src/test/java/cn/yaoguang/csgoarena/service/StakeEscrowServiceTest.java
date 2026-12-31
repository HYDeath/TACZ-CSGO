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
    void aConfirmationOnlyCountsForTheAmountItWasGivenFor() {
        UUID player = confirmedPlayer(Team.T);
        assertTrue(service.allConfirmed(session));

        session.replaceDefinition(new RoomDefinition("staked", "map", 1, 4, 5,
                RoomDefinition.GameMode.DEFUSAL, false, true, 900L));
        assertFalse(service.allConfirmed(session), "500 were confirmed, the room asks for 900");
        assertFalse(service.confirm(session, player));

        assertEquals(900L, service.ensurePending(session, player).amount());
        assertFalse(service.allConfirmed(session));
        assertTrue(service.confirm(session, player));
        assertTrue(service.allConfirmed(session));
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

    /** The economy plugin can be missing at one start; the stake must not count as paid back then. */
    @Test
    void aStakeStaysHeldUntilTheEconomyIsThere() {
        UUID player = confirmedPlayer(Team.T);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());

        service.setMarketTax(new NoRewardMarketTaxPort());
        service.recoverAtStartup();
        assertEquals(StakeEscrow.State.LOCKED, service.find(session, player).orElseThrow().state());

        service.setMarketTax(tax);
        service.recoverAtStartup();
        assertEquals(1, tax.refundOps.size());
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
        UUID loser = confirmedPlayer(Team.CT);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        Map<UUID, Team> teams = new java.util.HashMap<>();
        session.participants().forEach((id, p) -> teams.put(id, p.team()));

        assertEquals(Map.of(winner, 500L, loser, -500L), service.outcome(session, "m1", Team.T, teams));
        assertEquals(Map.of(), service.outcome(session, "another match", Team.T, teams));
        service.settleAll(session, "m1", Team.T, teams).done().toCompletableFuture().join();

        assertEquals(Map.of(winner, 1000L), tax.payouts);
        assertTrue(service.escrowsOf(session.id()).isEmpty());
    }

    private UUID[] aMatchWhoseWinCannotBePaid(java.util.function.Supplier<CompletionStage<MarketTaxPort.StakeResult>> answer) {
        UUID winner = confirmedPlayer(Team.T);
        UUID second = confirmedPlayer(Team.T);
        UUID loser = confirmedPlayer(Team.CT);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        Map<UUID, Team> teams = new java.util.HashMap<>();
        session.participants().forEach((id, p) -> teams.put(id, p.team()));
        tax.payout = recipient -> recipient.equals(winner) ? answer.get() : null;
        var settled = service.settleAll(session, "m1", Team.T, teams).done().toCompletableFuture().join();
        assertTrue(settled == StakeEscrowService.Settled.WAITS || settled == StakeEscrowService.Settled.IN_DOUBT, "one of them has no money yet");
        assertEquals(java.util.Set.of(second), tax.payouts.keySet());
        assertEquals(List.of(winner), service.escrowsOf(session.id()).stream().map(StakeEscrow::playerId).toList());
        assertEquals(StakeEscrow.State.PENDING_ADMIN_REVIEW, service.find(session, winner).orElseThrow().state());
        return new UUID[]{winner, second, loser};
    }

    private static CompletionStage<MarketTaxPort.StakeResult> unavailable() {
        return CompletableFuture.completedFuture(new MarketTaxPort.StakeResult(MarketTaxPort.StakeOutcome.UNAVAILABLE, "no economy"));
    }

    @Test
    void anAdminHasAFailedPayoutMadeAgainAndOnlyOnce() {
        UUID[] players = aMatchWhoseWinCannotBePaid(StakeEscrowServiceTest::unavailable);
        assertEquals(new StakeEscrowService.Approved(0, 1, List.of()), service.adminApprove(session.id(), "admin", false).toCompletableFuture().join());

        tax.payout = recipient -> null;
        assertEquals(new StakeEscrowService.Approved(1, 0, List.of()), service.adminApprove(session.id(), "admin", false).toCompletableFuture().join());
        assertEquals(1500L, tax.payouts.get(players[0]) + tax.payouts.get(players[1]), "the whole pot and no more");
        assertEquals(tax.payoutOps.size(), java.util.Set.copyOf(tax.payoutOps).size());
        assertEquals(new StakeEscrowService.Approved(0, 0, List.of()), service.adminApprove(session.id(), "admin", false).toCompletableFuture().join());
        assertTrue(service.escrowsOf(session.id()).isEmpty());
        assertTrue(tax.refundOps.isEmpty());
    }

    @Test
    void aFailedPayoutIsMadeAtTheNextStart() {
        UUID[] players = aMatchWhoseWinCannotBePaid(() -> { throw new IllegalStateException("the economy is broken"); });

        tax.payout = recipient -> null;
        var next = new StakeEscrowService(new FileStakeLedger(temp.resolve("stakes").toFile(), LOG), tax, LOG);
        next.recoverAtStartup();
        assertEquals(1500L, tax.payouts.get(players[0]) + tax.payouts.get(players[1]));
        assertTrue(next.escrowsOf(session.id()).isEmpty());
        assertTrue(tax.refundOps.isEmpty());
    }

    private StakeEscrowService nextStart() {
        var next = new StakeEscrowService(new FileStakeLedger(temp.resolve("stakes").toFile(), LOG), tax, LOG);
        next.recoverAtStartup();
        return next;
    }

    private static CompletionStage<MarketTaxPort.StakeResult> doubtful() {
        return CompletableFuture.completedFuture(new MarketTaxPort.StakeResult(MarketTaxPort.StakeOutcome.IN_DOUBT, "who knows"));
    }

    @Test
    void anAdminEndsAPayoutOfWhichNobodyKnowsWhetherItArrived() {
        UUID winner = aMatchWhoseWinCannotBePaid(StakeEscrowServiceTest::doubtful)[0];
        var next = nextStart();
        assertEquals(StakeEscrow.State.PENDING_ADMIN_REVIEW, next.find(session, winner).orElseThrow().state(), "not paid by itself");

        var approved = next.adminApprove(session.id(), "admin", false).toCompletableFuture().join();
        assertEquals(0, approved.paid() + approved.waiting());
        assertEquals(List.of(750L), approved.byHand().stream().map(StakeEscrow::payout).toList(), "the admin is told how much it was");
        assertEquals(java.util.Set.of(750L), java.util.Set.copyOf(tax.payouts.values()));
        assertEquals(1, tax.payouts.size(), "only the other one was paid");
        assertTrue(next.escrowsOf(session.id()).isEmpty());
        assertTrue(new FileStakeLedger(temp.resolve("stakes").toFile(), LOG).all().isEmpty());
    }

    /** An older version left a settlement behind without the share of each. */
    @Test
    void anUnknownShareIsNeverAskedOfTheEconomy() throws java.io.IOException {
        UUID player = confirmedPlayer(Team.T);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        StakeEscrow old = service.find(session, player).orElseThrow();
        old.beginSettle("system", 7L);
        ledger.save(old);
        java.nio.file.Path file = temp.resolve("stakes/active/" + old.escrowId() + ".properties");
        java.nio.file.Files.write(file, java.nio.file.Files.readAllLines(file, java.nio.charset.StandardCharsets.ISO_8859_1).stream()
                .filter(line -> !line.startsWith("payout")).toList(), java.nio.charset.StandardCharsets.ISO_8859_1);
        tax.payout = recipient -> { throw new AssertionError("no payout of -1"); };

        var next = nextStart();
        var approved = next.adminApprove(session.id(), "admin", false).toCompletableFuture().join();
        assertEquals(List.of(player), approved.byHand().stream().map(StakeEscrow::playerId).toList());
        assertEquals(500L, approved.byHand().getFirst().amount());
        assertTrue(next.escrowsOf(session.id()).isEmpty());
        assertTrue(tax.refundOps.isEmpty());
    }

    @Test
    void aSettlementThatWasOnlyHalfWrittenDownGivesEverybodyHisStakeBack() {
        UUID winner = confirmedPlayer(Team.T);
        UUID loser = confirmedPlayer(Team.CT);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        StakeEscrow half = service.find(session, winner).orElseThrow();
        half.beginSettle("system", 1000L);
        ledger.save(half);
        assertEquals(StakeEscrow.State.LOCKED, service.find(session, loser).orElseThrow().state());
        var next = nextStart();
        assertEquals(2, tax.refundOps.size());
        assertEquals(Map.of(), tax.payouts);
        assertTrue(next.escrowsOf(session.id()).isEmpty());
    }

    @Test
    void aSettlementThatCannotBeWrittenDownIsARefund() throws java.io.IOException {
        UUID winner = confirmedPlayer(Team.T);
        UUID loser = confirmedPlayer(Team.CT);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        java.nio.file.Files.createDirectory(temp.resolve("stakes/active/" + FileStakeLedger.escrowId(session.id(), loser) + ".properties.tmp"));
        var settlement = service.settleAll(session, "m1", Team.T, Map.of(winner, Team.T, loser, Team.CT));
        assertTrue(settlement.refund(), "and nobody is shown a win");
        assertEquals(StakeEscrowService.Settled.PAID, settlement.done().toCompletableFuture().join());
        assertEquals(2, tax.refundOps.size());
        assertEquals(Map.of(), tax.payouts);
        assertTrue(service.escrowsOf(session.id()).isEmpty());
    }

    @Test
    void whenItCannotBeGivenBackEitherItIsHeldAsBefore() throws java.io.IOException {
        UUID winner = confirmedPlayer(Team.T);
        UUID loser = confirmedPlayer(Team.CT);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        UUID last = service.escrowsOf(session.id()).getLast().playerId();
        java.nio.file.Path block = temp.resolve("stakes/active/" + FileStakeLedger.escrowId(session.id(), last) + ".properties.tmp");
        java.nio.file.Files.createDirectory(block);
        tax.refund = stake -> { throw new IllegalStateException("broken"); };
        var settlement = service.settleAll(session, "m1", Team.T, Map.of(winner, Team.T, loser, Team.CT));
        assertTrue(settlement.refund());
        assertEquals(StakeEscrowService.Settled.WAITS, settlement.done().toCompletableFuture().join());
        assertTrue(service.held(session.id()));
        for (StakeEscrow escrow : new FileStakeLedger(temp.resolve("stakes").toFile(), LOG).all()) {
            assertEquals(StakeEscrow.State.LOCKED, escrow.state());
            assertEquals(StakeEscrow.UNKNOWN_PAYOUT, escrow.payout());
        }
        java.nio.file.Files.delete(block);
        tax.refund = stake -> {};
        assertTrue(nextStart().escrowsOf(session.id()).isEmpty());
        assertEquals(2, tax.refundOps.size());
    }

    /** The server died between the economy taking the money and the stake being LOCKED. */
    @Test
    void aStakeThatWasBeingFrozenIsGivenBack() {
        confirmedPlayer(Team.T);
        tax.nextFreeze = new CompletableFuture<>();
        service.lockAll(session, "m1");
        var next = nextStart();
        assertEquals(1, tax.refundOps.size());
        assertTrue(tax.refundOps.getFirst().endsWith("-refund-m1"));
        assertTrue(next.escrowsOf(session.id()).isEmpty());
    }

    /** The room is closed while the economy is asked, and the server dies before the answer. */
    @Test
    void aCancelledFreezeStaysOnTheDiskUntilTheEconomyHasAnswered() {
        confirmedPlayer(Team.T);
        CompletableFuture<MarketTaxPort.StakeResult> pending = new CompletableFuture<>();
        tax.nextFreeze = pending;
        service.lockAll(session, "m1");
        service.refundAll(session.id(), "room-closed").toCompletableFuture().join();
        assertTrue(tax.refundOps.isEmpty(), "there is nothing to give back yet");
        assertEquals(1, new FileStakeLedger(temp.resolve("stakes").toFile(), LOG).all().size());

        tax.refund = stake -> { throw new IllegalStateException("broken"); };
        pending.complete(new MarketTaxPort.StakeResult(MarketTaxPort.StakeOutcome.HELD, "ok"));
        tax.refund = stake -> {};
        assertTrue(nextStart().escrowsOf(session.id()).isEmpty());
        assertEquals(1, tax.refundOps.size());
    }

    /** The answer got lost, the money did not. */
    @Test
    void aFreezeThatFailsWithoutAnAnswerIsAskedBack() {
        confirmedPlayer(Team.T);
        tax.nextFreeze = CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException());
        assertFalse(service.lockAll(session, "m1").toCompletableFuture().join());
        assertEquals(1, tax.refundOps.size());
        assertTrue(service.escrowsOf(session.id()).isEmpty());
    }

    @Test
    void aFreezeTheEconomyRefusesHasNothingToGiveBack() {
        confirmedPlayer(Team.T);
        tax.nextFreeze = CompletableFuture.completedFuture(new MarketTaxPort.StakeResult(MarketTaxPort.StakeOutcome.REJECTED, "too poor"));
        assertFalse(service.lockAll(session, "m1").toCompletableFuture().join());
        assertTrue(tax.refundOps.isEmpty());
        assertTrue(service.escrowsOf(session.id()).isEmpty());
    }

    /** Another economy plugin answers after a restart: it does not know the stake, but that does not mean that it was given back. */
    @Test
    void whatAnotherEconomyHoldsIsNotWrittenOff() {
        UUID player = confirmedPlayer(Team.T);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        tax.notFound = true;
        var next = nextStart();
        assertEquals(StakeEscrow.State.LOCKED, next.find(session, player).orElseThrow().state());
        assertEquals(1, next.waiting(room -> false).size());
        assertEquals(0, next.waiting(room -> true).size(), "in a match it only is what it should be");
        assertEquals(new StakeEscrowService.Approved(0, 1, List.of()), next.adminApprove(session.id(), "admin", false).toCompletableFuture().join());

        tax.notFound = false;
        assertEquals(new StakeEscrowService.Approved(1, 0, List.of()), next.adminApprove(session.id(), "admin", false).toCompletableFuture().join());
        assertTrue(next.escrowsOf(session.id()).isEmpty());
    }

    @Test
    void anAdminClosesWhatTheEconomyWillNeverPay() {
        UUID winner = aMatchWhoseWinCannotBePaid(StakeEscrowServiceTest::unavailable)[0];
        assertEquals(List.of(winner), service.adminClose(session.id(), "admin", true).stream().map(StakeEscrow::playerId).toList());
        assertTrue(service.escrowsOf(session.id()).isEmpty());
        assertEquals(1, tax.payouts.size());
        assertTrue(tax.refundOps.isEmpty());
    }

    /** Otherwise the next start would pay what the admin has paid by hand. */
    @Test
    void whatCannotBeWrittenAsClosedStaysOpen() throws java.io.IOException {
        UUID winner = aMatchWhoseWinCannotBePaid(StakeEscrowServiceTest::unavailable)[0];
        java.nio.file.Path block = temp.resolve("stakes/active/" + FileStakeLedger.escrowId(session.id(), winner) + ".properties.tmp");
        java.nio.file.Files.createDirectory(block);
        assertEquals(List.of(), service.adminClose(session.id(), "admin", false));
        assertEquals(StakeEscrow.State.PENDING_ADMIN_REVIEW, service.find(session, winner).orElseThrow().state());
        java.nio.file.Files.delete(block);
        assertEquals(1, service.adminClose(session.id(), "admin", false).size());
        tax.payout = recipient -> null;
        assertTrue(nextStart().escrowsOf(session.id()).isEmpty());
        assertEquals(1, tax.payouts.size(), "not paid again");
    }

    /** The economy did not answer, neither to the freeze nor to the refund: the next match must not forget it. */
    @Test
    void aStakeOfWhichTheEconomyHasSaidNothingDoesNotCountForTheNextMatch() {
        UUID player = confirmedPlayer(Team.T);
        tax.nextFreeze = CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException());
        tax.refund = stake -> { throw new IllegalStateException("broken"); };
        assertFalse(service.lockAll(session, "m1").toCompletableFuture().join());
        assertFalse(service.allConfirmed(session));
        assertTrue(service.held(session.id()));
        assertFalse(service.cancel(session, player, "player-cancel").toCompletableFuture().join());

        tax.refund = stake -> {};
        assertTrue(service.cancel(session, player, "player-cancel").toCompletableFuture().join());
        assertTrue(tax.refundOps.getLast().endsWith("-refund-m1"));
        assertFalse(service.held(session.id()));
        assertEquals(StakeEscrow.State.PENDING_CONFIRMATION, service.ensurePending(session, player).state());
    }

    @Test
    void nobodyClosesAStakeWhoseMoneyIsOnItsWay() {
        confirmedPlayer(Team.T);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        tax.nextRefund = new CompletableFuture<>();
        var refund = tax.nextRefund;
        service.refundAll(session.id(), "room-closed");
        assertEquals(List.of(), service.adminClose(session.id(), "admin", false));
        assertEquals(List.of(), service.waiting(room -> false));
        refund.complete(new MarketTaxPort.StakeResult(MarketTaxPort.StakeOutcome.UNAVAILABLE, "no"));
        assertEquals(List.of("closed"), service.adminClose(session.id(), "admin", false).stream().map(StakeEscrow::doubt).toList());
    }

    @Test
    void aStakeInAMatchIsNotForTheAdmin() {
        confirmedPlayer(Team.T);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        assertEquals(List.of(), service.adminClose(session.id(), "admin", true));
        assertEquals(new StakeEscrowService.Approved(0, 0, List.of()), service.adminApprove(session.id(), "admin", true).toCompletableFuture().join());
        assertEquals(1, service.adminClose(session.id(), "admin", false).size());
    }

    /** Both ledgers as they are when the server dies in the middle of the economy taking the money. */
    @Test
    void withTheLedgerOfVaultNothingIsLostWithoutAWord() throws java.io.IOException {
        UUID player = confirmedPlayer(Team.T);
        var economy = new VaultMarketTaxPortTest.FakeEconomy();
        economy.balances.put(player, 600L);
        economy.during = () -> { throw new IllegalStateException("the server dies here"); };
        service.setMarketTax(new VaultMarketTaxPort(economy, temp.resolve("vault.tsv"), LOG));
        assertFalse(service.lockAll(session, "m1").toCompletableFuture().join());

        economy.during = () -> {};
        var next = new StakeEscrowService(new FileStakeLedger(temp.resolve("stakes").toFile(), LOG),
                new VaultMarketTaxPort(economy, temp.resolve("vault.tsv"), LOG), LOG);
        next.recoverAtStartup();
        assertEquals(100L, economy.balances.get(player));
        StakeEscrow open = next.waiting(room -> false).getFirst();
        assertEquals("freeze", open.doubt());
        assertEquals(List.of(player), next.adminApprove(session.id(), "admin", false).toCompletableFuture().join().byHand().stream().map(StakeEscrow::playerId).toList());
        assertEquals(100L, economy.balances.get(player), "the admin pays, not we");
    }

    @Test
    void anOfferNobodyWasAskedMoneyForIsOnlyVoided() {
        confirmedPlayer(Team.T);
        assertTrue(nextStart().escrowsOf(session.id()).isEmpty());
        assertTrue(tax.refundOps.isEmpty());
    }

    @Test
    void aStakeOfWhichNobodyKnowsWhetherItWasTakenWaitsForTheAdmin() {
        UUID player = confirmedPlayer(Team.T);
        tax.nextFreeze = doubtful().toCompletableFuture();
        assertFalse(service.lockAll(session, "m1").toCompletableFuture().join());
        assertEquals(StakeEscrow.State.PENDING_ADMIN_REVIEW, service.find(session, player).orElseThrow().state());
        service.refundAll(session.id(), "room-closed").toCompletableFuture().join();
        assertEquals(List.of(500L), service.adminApprove(session.id(), "admin", false).toCompletableFuture().join()
                .byHand().stream().map(StakeEscrow::amount).toList());
        assertTrue(tax.refundOps.isEmpty());
        assertEquals(StakeEscrow.State.PENDING_CONFIRMATION, service.ensurePending(session, player).state(), "he may stake again");
    }

    @Test
    void anEconomyThatThrowsDoesNotKeepTheStakesOfTheOthers() {
        UUID first = confirmedPlayer(Team.T);
        UUID second = confirmedPlayer(Team.CT);
        assertTrue(service.lockAll(session, "m1").toCompletableFuture().join());
        tax.refund = stake -> { if (stake.endsWith(first.toString())) throw new IllegalStateException("broken"); };
        service.refundAll(session.id(), "tie").toCompletableFuture().join();
        assertEquals(StakeEscrow.State.LOCKED, service.find(session, first).orElseThrow().state());
        assertTrue(service.find(session, second).isEmpty());
    }

    @Test
    void whoLeavesTheRoomDoesNotLoseAWinThatIsStillToBePaid() {
        UUID winner = aMatchWhoseWinCannotBePaid(StakeEscrowServiceTest::unavailable)[0];
        assertFalse(service.cancel(session, winner, "leave-lobby").toCompletableFuture().join());
        service.refundAll(session.id(), "room-closed").toCompletableFuture().join();
        assertEquals(750L, service.find(session, winner).orElseThrow().payout());
        assertTrue(tax.refundOps.isEmpty());
    }

    private static final class FakeMarketTax implements MarketTaxPort {
        final List<String> payoutOps = new ArrayList<>();
        java.util.function.Function<UUID, CompletionStage<StakeResult>> payout = recipient -> null;
        final List<UUID> frozenPlayers = new ArrayList<>();
        final List<String> refundOps = new ArrayList<>();
        java.util.function.Consumer<String> refund = stake -> {};
        boolean notFound;
        final Map<UUID, Long> payouts = new java.util.HashMap<>();
        CompletableFuture<StakeResult> nextFreeze;
        CompletableFuture<StakeResult> nextRefund;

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
            refund.accept(stakeId);
            if (nextRefund != null) {
                var f = nextRefund;
                nextRefund = null;
                return f;
            }
            if (notFound) return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.NOT_FOUND, ""));
            refundOps.add(operationId);
            return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.REFUNDED, ""));
        }

        @Override
        public CompletionStage<StakeResult> settleStakePayout(String requestId, String operationId,
                                                              UUID recipient, long amount, String description) {
            var other = payout.apply(recipient);
            if (other != null) return other;
            payoutOps.add(operationId);
            payouts.merge(recipient, amount, Long::sum);
            return CompletableFuture.completedFuture(new StakeResult(StakeOutcome.PAID, ""));
        }
    }

    @Test
    void nobodyConfirmsRulesHeHasNotBeenToldAbout() {
        UUID player = UUID.randomUUID();
        session.addParticipant(player, Team.T);
        service.ensurePending(session, player);
        session.rulesChangedFrom(session.def());
        assertFalse(service.confirm(session, player), "the owner is still changing them");
        session.rulesTold();
        assertFalse(service.confirm(session, player), "they were announced a moment ago");
    }
}
