package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.BombObjective;
import cn.yaoguang.csgoarena.domain.BombSite;
import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Round;
import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static cn.yaoguang.csgoarena.service.CombatActionService.ActionRequest;
import static cn.yaoguang.csgoarena.service.CombatActionService.ActionType;
import static cn.yaoguang.csgoarena.service.CombatActionService.Decision;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefuseLingerTest {
    private static final String GUN_ID = "tacz:ak47";

    private final UUID terrorist = UUID.randomUUID();
    private final UUID counterTerrorist = UUID.randomUUID();

    private RoomSession plantedLiveSession() {
        RoomSession session = new RoomSession(UUID.randomUUID(),
                new RoomDefinition("de_test", "world", 2, 10, 5));
        session.addParticipant(terrorist, Team.T);
        session.addParticipant(counterTerrorist, Team.CT);
        Match match = new Match("match", session.id(), session.def().rules());
        session.setMatch(match);
        match.startNextRound("round");
        session.beginRoundRoster("round");
        session.setState(RoomState.LIVE);
        BombRuntimeService runtime = new BombRuntimeService();
        assertTrue(runtime.assign(session, terrorist));
        session.match().orElseThrow().currentRound().orElseThrow().startLive();
        assertTrue(runtime.plant(session, terrorist, BombSite.A));
        return session;
    }

    @Test
    void defuseKeepsRoomAndRoundLiveSoPlayersCanStillFight() {
        RoomSession session = plantedLiveSession();
        Round round = session.match().orElseThrow().currentRound().orElseThrow();
        assertTrue(new BombRuntimeService().defuse(session, counterTerrorist));
        assertEquals(BombObjective.State.DEFUSED, round.bomb().orElseThrow().state());
        assertEquals(RoundPhase.LIVE, round.phase());
        assertTrue(round.winner().isEmpty());
        assertEquals(RoomState.LIVE, session.state());

        session.beginDefuseLinger();
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        snapshot.publishRoom(session.id(), session.state(), "match", "round", RoundPhase.LIVE,
                MatchRules.competitive(5), Map.of(terrorist, Team.T, counterTerrorist, Team.CT),
                Map.of(terrorist, Set.of(GUN_ID)));
        assertEquals(Decision.ALLOW, snapshot.authorize(
                new ActionRequest(terrorist, ActionType.GUN_FIRE, GUN_ID)).decision());
    }

    @Test
    void deathsStillEliminateDuringDefuseLinger() {
        RoomSession session = plantedLiveSession();
        new BombRuntimeService().defuse(session, counterTerrorist);
        session.beginDefuseLinger();
        assertTrue(session.eliminate("round", terrorist));
        assertFalse(session.isAlive("round", terrorist));
        assertTrue(session.isAlive("round", counterTerrorist));
        assertNull(RoundEvalPolicy.elimination(false, session.isCombatLinger(),
                session.aliveCount("round", Team.T), session.aliveCount("round", Team.CT)));
        session.clearDefuseLinger();
        Round round = session.match().orElseThrow().currentRound().orElseThrow();
        round.end(Team.CT, RoundEndReason.BOMB_DEFUSED);
        assertEquals(RoundPhase.ENDED, round.phase());
        assertEquals(Team.CT, round.winner().orElseThrow());
    }
}
