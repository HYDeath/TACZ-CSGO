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

class ExplodeLingerTest {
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
    void explodeKeepsRoomAndRoundLiveSoPlayersCanStillFight() {
        RoomSession session = plantedLiveSession();
        Round round = session.match().orElseThrow().currentRound().orElseThrow();
        assertTrue(new BombRuntimeService().explode(session));
        assertEquals(BombObjective.State.EXPLODED, round.bomb().orElseThrow().state());
        assertEquals(RoundPhase.LIVE, round.phase());
        assertTrue(round.winner().isEmpty());
        assertEquals(RoomState.LIVE, session.state());

        session.beginExplodeLinger();
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        snapshot.publishRoom(session.id(), session.state(), "match", "round", RoundPhase.LIVE,
                MatchRules.competitive(5), Map.of(terrorist, Team.T, counterTerrorist, Team.CT),
                Map.of(terrorist, Set.of(GUN_ID)));
        assertEquals(Decision.ALLOW, snapshot.authorize(
                new ActionRequest(terrorist, ActionType.GUN_FIRE, GUN_ID)).decision());
    }

    @Test
    void deathsStillEliminateDuringExplodeLinger() {
        RoomSession session = plantedLiveSession();
        new BombRuntimeService().explode(session);
        session.beginExplodeLinger();
        assertTrue(session.eliminate("round", terrorist));
        assertFalse(session.isAlive("round", terrorist));
        assertTrue(session.isAlive("round", counterTerrorist));
    }

    @Test
    void tickEvalMustNotChangeWinnerUntilLingerEnds() {
        assertNull(RoundEvalPolicy.elimination(false, true, 0, 2));
        assertNull(RoundEvalPolicy.elimination(false, true, 2, 0));
        RoomSession session = plantedLiveSession();
        new BombRuntimeService().explode(session);
        session.beginExplodeLinger();
        Round round = session.match().orElseThrow().currentRound().orElseThrow();
        var decision = RoundEvalPolicy.elimination(round.bomb().orElseThrow().isPlanted(),
                session.isExplodeLinger(), session.aliveCount("round", Team.T),
                session.aliveCount("round", Team.CT));
        assertNull(decision);
        session.clearExplodeLinger();
        round.end(Team.T, RoundEndReason.BOMB_EXPLODED);
        assertEquals(RoundPhase.ENDED, round.phase());
        assertEquals(Team.T, round.winner().orElseThrow());
        assertEquals(RoundEndReason.BOMB_EXPLODED, round.endReason().orElseThrow());
    }
}
