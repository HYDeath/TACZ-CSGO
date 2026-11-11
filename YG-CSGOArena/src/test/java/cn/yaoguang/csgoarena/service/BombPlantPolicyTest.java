package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static cn.yaoguang.csgoarena.service.CombatActionService.ActionRequest;
import static cn.yaoguang.csgoarena.service.CombatActionService.ActionType;
import static cn.yaoguang.csgoarena.service.CombatActionService.Authorization;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BombPlantPolicyTest {
    private static final String C4 = "lrtactical:c4";

    @Test
    void unmanagedAndLobbyAreFreePlant() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID outside = UUID.randomUUID();
        assertEquals(BombPlantPolicy.Mode.FREE, BombPlantPolicy.of(
                snapshot.authorize(new ActionRequest(outside, ActionType.BOMB_PLANT, C4))));

        UUID roomId = UUID.randomUUID();
        UUID lobby = UUID.randomUUID();
        snapshot.publishRoom(roomId, RoomState.LOBBY, null, null, null,
                MatchRules.competitive(8), Map.of(lobby, Team.T), Map.of());
        assertEquals(BombPlantPolicy.Mode.FREE, BombPlantPolicy.of(
                snapshot.authorize(new ActionRequest(lobby, ActionType.BOMB_PLANT, C4))));
    }

    @Test
    void liveDefusalAllowsOnlyBombSites() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID roomId = UUID.randomUUID();
        UUID planter = UUID.randomUUID();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE,
                MatchRules.competitive(8), Map.of(planter, Team.T), Map.of());
        assertEquals(BombPlantPolicy.Mode.ARENA_SITES, BombPlantPolicy.of(
                snapshot.authorize(new ActionRequest(planter, ActionType.BOMB_PLANT, C4))));
    }

    @Test
    void freezeTdmAndSpectatorStayDenied() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID roomId = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        UUID spectator = UUID.randomUUID();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.FREEZE,
                MatchRules.competitive(8), Map.of(player, Team.T, spectator, Team.SPECTATOR), Map.of());
        assertEquals(BombPlantPolicy.Mode.DENY, BombPlantPolicy.of(
                snapshot.authorize(new ActionRequest(player, ActionType.BOMB_PLANT, C4))));
        assertEquals(BombPlantPolicy.Mode.DENY, BombPlantPolicy.of(
                snapshot.authorize(new ActionRequest(spectator, ActionType.BOMB_PLANT, C4))));

        snapshot.publishRoom(roomId, RoomState.LIVE, "tdm", "round-1", RoundPhase.LIVE,
                MatchRules.teamDeathmatch(50), Map.of(player, Team.T), Map.of());
        assertEquals(BombPlantPolicy.Mode.DENY, BombPlantPolicy.of(
                snapshot.authorize(new ActionRequest(player, ActionType.BOMB_PLANT, C4))));
    }

    @Test
    void nullAuthorizationIsFreePlant() {
        assertEquals(BombPlantPolicy.Mode.FREE, BombPlantPolicy.of((Authorization) null));
    }
}
