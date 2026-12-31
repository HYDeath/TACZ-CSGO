package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.BombSite;
import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BombRuntimeServiceTest {

    private final UUID terrorist = UUID.randomUUID();
    private final UUID secondTerrorist = UUID.randomUUID();
    private final UUID counterTerrorist = UUID.randomUUID();

    /** Session with a round in FREEZE; the bomb must be assigned before {@link #goLive}. */
    private RoomSession liveSession() {
        RoomSession session = new RoomSession(UUID.randomUUID(),
                new RoomDefinition("de_test", "world", 2, 10, 5));
        session.addParticipant(terrorist, Team.T);
        session.addParticipant(secondTerrorist, Team.T);
        session.addParticipant(counterTerrorist, Team.CT);
        Match match = new Match("match", session.id(), session.def().rules());
        session.setMatch(match);
        match.startNextRound("round");
        session.beginRoundRoster("round");
        return session;
    }

    private static void goLive(RoomSession session) {
        session.match().orElseThrow().currentRound().orElseThrow().startLive();
    }

    @Test
    void onlyAssignedTCarrierCanPlant() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        assertTrue(runtime.assign(session, terrorist));
        assertFalse(runtime.plant(session, counterTerrorist, BombSite.A));
        assertTrue(runtime.plant(session, terrorist, BombSite.B));
        assertEquals(BombSite.B, session.match().orElseThrow()
                .currentRound().orElseThrow().bomb().orElseThrow().site().orElseThrow());
    }

    @Test
    void onlyTheCarrierCanDropTheBomb() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        runtime.assign(session, terrorist);
        goLive(session);
        assertFalse(runtime.onCarrierDrop(session, counterTerrorist));
        assertFalse(runtime.onCarrierDrop(session, secondTerrorist));
        assertTrue(runtime.onCarrierDrop(session, terrorist, "world", 3.0, 64.0, 9.0));
        assertEquals("world", session.match().orElseThrow().currentRound().orElseThrow()
                .bomb().orElseThrow().dropLocation().orElseThrow().world());
        assertFalse(runtime.onCarrierDrop(session, terrorist), "drop is one-shot");
    }

    @Test
    void onlyAliveTCanPickUpDroppedBomb() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        runtime.assign(session, terrorist);
        goLive(session);
        runtime.onCarrierDrop(session, terrorist);
        assertFalse(runtime.canPickup(session, counterTerrorist), "CT must never carry the bomb");
        assertTrue(runtime.canPickup(session, secondTerrorist));
        session.eliminate("round", secondTerrorist);
        assertFalse(runtime.canPickup(session, secondTerrorist), "dead T cannot pick up");
        assertTrue(runtime.canPickup(session, terrorist));
        assertTrue(runtime.confirmPickup(session, terrorist));
        assertTrue(runtime.isCarrier(session, terrorist));
        assertFalse(runtime.confirmPickup(session, terrorist), "pickup is one-shot");
    }

    @Test
    void carrierDisconnectDropsBombOnTheGround() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        runtime.assign(session, terrorist);
        goLive(session);
        assertNull(runtime.onCarrierDisconnect(session, terrorist, "world", 4.0, 64.0, -2.0));
        assertFalse(runtime.isCarrier(session, terrorist));
        assertEquals("world", session.match().orElseThrow().currentRound().orElseThrow()
                .bomb().orElseThrow().dropLocation().orElseThrow().world());
        assertFalse(runtime.isCarrier(session, secondTerrorist));
        assertEquals(cn.yaoguang.csgoarena.domain.BombObjective.State.DROPPED,
                session.match().orElseThrow().currentRound().orElseThrow().bomb().orElseThrow().state());
        assertTrue(runtime.canPickup(session, secondTerrorist));
    }

    @Test
    void soleCarrierDisconnectLeavesBombDropped() {
        RoomSession session = liveSession();
        session.eliminate("round", secondTerrorist);
        BombRuntimeService runtime = new BombRuntimeService();
        runtime.assign(session, terrorist);
        goLive(session);
        assertNull(runtime.onCarrierDisconnect(session, terrorist));
        assertEquals(cn.yaoguang.csgoarena.domain.BombObjective.State.DROPPED,
                session.match().orElseThrow().currentRound().orElseThrow().bomb().orElseThrow().state());
    }

    @Test
    void aCarrierWhoGoesBeforeHeHasTheBombLeavesItToAnother() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        assertTrue(runtime.isMissing(session), "a round that began without a T");
        assertTrue(runtime.assign(session, terrorist));
        assertFalse(runtime.isMissing(session));
        assertFalse(runtime.assign(session, secondTerrorist), "somebody has it");
        goLive(session);
        assertTrue(runtime.onCarrierDrop(session, terrorist));
        assertTrue(runtime.isMissing(session), "it lies nowhere");
        assertFalse(runtime.assign(session, counterTerrorist));
        assertTrue(runtime.assign(session, secondTerrorist));
        assertTrue(runtime.isCarrier(session, secondTerrorist));
        runtime.onCarrierDrop(session, secondTerrorist, "world", 1.0, 64.0, 1.0);
        assertFalse(runtime.isMissing(session), "it lies there for whoever takes it up");
        assertFalse(runtime.assign(session, terrorist));
    }

    @Test
    void aLiveRoundWithoutABombGetsNone() {
        RoomSession session = liveSession();
        goLive(session);
        BombRuntimeService runtime = new BombRuntimeService();
        assertFalse(runtime.isMissing(session));
        assertFalse(runtime.assign(session, terrorist));
    }

    @Test
    void nonCarrierDisconnectDoesNothing() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        runtime.assign(session, terrorist);
        goLive(session);
        assertNull(runtime.onCarrierDisconnect(session, secondTerrorist));
        assertTrue(runtime.isCarrier(session, terrorist));
    }

    @Test
    void explodeDoesNotEndTheRound() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        runtime.assign(session, terrorist);
        goLive(session);
        assertTrue(runtime.plant(session, terrorist, BombSite.A));
        assertTrue(runtime.explode(session));
        var round = session.match().orElseThrow().currentRound().orElseThrow();
        assertEquals(cn.yaoguang.csgoarena.domain.RoundPhase.LIVE, round.phase());
        assertTrue(round.winner().isEmpty());
        assertEquals(cn.yaoguang.csgoarena.domain.BombObjective.State.EXPLODED,
                round.bomb().orElseThrow().state());
    }

    @Test
    void clearRoundWithoutPluginIsSafe() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        runtime.assign(session, terrorist);
        goLive(session);
        assertDoesNotThrow(() -> runtime.clearRound(session, "round-end"));
    }

    @Test
    void decidedCtWipeDoesNotAllowPlantOrEconomy() {
        RoomSession session = liveSession();
        BombRuntimeService runtime = new BombRuntimeService();
        runtime.assign(session, terrorist);
        goLive(session);
        session.match().orElseThrow().currentRound().orElseThrow()
                .end(Team.T, cn.yaoguang.csgoarena.domain.RoundEndReason.CT_ELIMINATED);
        assertFalse(LingerPlantPolicy.plantable(
                cn.yaoguang.csgoarena.domain.RoundPhase.ENDED,
                cn.yaoguang.csgoarena.domain.RoundEndReason.CT_ELIMINATED,
                cn.yaoguang.csgoarena.domain.BombObjective.State.CARRIED));
        assertFalse(LingerPlantPolicy.awardPlant(
                cn.yaoguang.csgoarena.domain.RoundPhase.ENDED,
                cn.yaoguang.csgoarena.domain.RoundEndReason.CT_ELIMINATED));
        assertFalse(session.match().orElseThrow().currentRound().orElseThrow()
                .bomb().orElseThrow().countsAsPlantedForEconomy());
    }
}
