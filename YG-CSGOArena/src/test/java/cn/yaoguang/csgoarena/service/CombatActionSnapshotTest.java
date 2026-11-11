package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static cn.yaoguang.csgoarena.service.CombatActionService.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatActionSnapshotTest {
    private static final String GUN_ID = "tacz:ak47";

    @Test
    void unmanagedPlayerPassesThroughButLobbyAndSpectatorDeny() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID unmanaged = UUID.randomUUID();
        assertEquals(Decision.NOT_MANAGED, snapshot.authorize(
                new ActionRequest(unmanaged, ActionType.GUN_FIRE, GUN_ID)).decision());

        UUID roomId = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        UUID spectator = UUID.randomUUID();
        snapshot.publishRoom(roomId, RoomState.LOBBY, null, null, null,
                MatchRules.competitive(8), Map.of(player, Team.T, spectator, Team.SPECTATOR), Map.of());
        assertEquals(Reason.ROOM_NOT_LIVE, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_FIRE, GUN_ID)).reason());
        assertEquals(Reason.SPECTATOR, snapshot.authorize(
                new ActionRequest(spectator, ActionType.GUN_FIRE, GUN_ID)).reason());
    }

    @Test
    void liveRoundRequiresAllowedActionAndExactLoadoutId() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID roomId = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        MatchRules rules = MatchRules.competitive(8);
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE,
                rules, Map.of(player, Team.CT), Map.of(player, Set.of(GUN_ID)));

        assertEquals(Decision.ALLOW, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_FIRE, GUN_ID)).decision());
        assertEquals(Reason.ITEM_NOT_ALLOWED, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_FIRE, "tacz:m4a1")).reason());

        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.FREEZE,
                rules, Map.of(player, Team.CT), Map.of(player, Set.of(GUN_ID)));
        assertEquals(Reason.ACTION_DISABLED, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_FIRE, GUN_ID)).reason());
        assertEquals(Decision.ALLOW, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_RELOAD, GUN_ID)).decision());
    }

    @Test
    void decidedRoundLingerStillAllowsGunfire() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID roomId = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        MatchRules rules = MatchRules.competitive(8);
        snapshot.publishRoom(roomId, RoomState.ROUND_END, "match-1", "round-1", RoundPhase.ENDED,
                rules, Map.of(player, Team.T), Map.of());
        assertEquals(Decision.ALLOW, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_FIRE, GUN_ID)).decision());
        assertEquals(Decision.ALLOW, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_RELOAD, GUN_ID)).decision());
        assertEquals(Reason.ROUND_NOT_ACTIVE, snapshot.authorize(
                new ActionRequest(player, ActionType.BOMB_PLANT, "lrtactical:c4")).reason());
        assertEquals(Reason.ROUND_NOT_ACTIVE, snapshot.authorize(
                new ActionRequest(player, ActionType.BOMB_DEFUSE, "lrtactical:c4")).reason());
    }

    @Test
    void deadCombatantCannotMeleeOrPlant() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID roomId = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        MatchRules rules = MatchRules.competitive(8);
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE,
                rules, Map.of(player, Team.T), Map.of(), Map.of(player, Boolean.FALSE));
        assertEquals(Reason.SPECTATOR, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_MELEE, GUN_ID)).reason());
        assertEquals(Reason.SPECTATOR, snapshot.authorize(
                new ActionRequest(player, ActionType.MELEE_ATTACK, "cs2knife:karambit")).reason());
        assertEquals(Reason.SPECTATOR, snapshot.authorize(
                new ActionRequest(player, ActionType.BOMB_PLANT, "lrtactical:c4")).reason());
        assertEquals(Decision.ALLOW, snapshot.authorize(
                new ActionRequest(player, ActionType.GUN_RELOAD, GUN_ID)).decision());
    }

    @Test
    void c4AcquisitionRequiresActiveNonSpectatorParticipant() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID roomId = UUID.randomUUID();
        UUID player = UUID.randomUUID();
        UUID spectator = UUID.randomUUID();
        MatchRules rules = MatchRules.competitive(8);

        assertFalse(snapshot.canAcquire(player, "lrtactical:c4"));
        snapshot.publishRoom(roomId, RoomState.LOBBY, null, null, null,
                rules, Map.of(player, Team.T), Map.of());
        assertFalse(snapshot.canAcquire(player, "lrtactical:c4"));

        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.FREEZE,
                rules, Map.of(player, Team.T, spectator, Team.SPECTATOR), Map.of());
        assertTrue(snapshot.canAcquire(player, "lrtactical:c4"));
        assertFalse(snapshot.canAcquire(spectator, "lrtactical:c4"));
        assertFalse(snapshot.canAcquire(player, "lrtactical:smoke"));

        snapshot.publishRoom(roomId, RoomState.ROUND_END, "match-1", "round-1", RoundPhase.ENDED,
                rules, Map.of(player, Team.T), Map.of());
        assertFalse(snapshot.canAcquire(player, "lrtactical:c4"));
    }

    @Test
    void republishAndRemovalDoNotLeaveStalePlayers() {
        CombatActionSnapshot snapshot = new CombatActionSnapshot();
        UUID roomId = UUID.randomUUID();
        UUID oldPlayer = UUID.randomUUID();
        UUID currentPlayer = UUID.randomUUID();
        MatchRules rules = MatchRules.competitive(8);
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE,
                rules, Map.of(oldPlayer, Team.T), Map.of());
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-2", RoundPhase.LIVE,
                rules, Map.of(currentPlayer, Team.CT), Map.of());
        assertEquals(Decision.NOT_MANAGED, snapshot.authorize(
                new ActionRequest(oldPlayer, ActionType.GUN_FIRE, GUN_ID)).decision());
        snapshot.removePlayer(currentPlayer);
        assertEquals(Decision.NOT_MANAGED, snapshot.authorize(
                new ActionRequest(currentPlayer, ActionType.GUN_FIRE, GUN_ID)).decision());

        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-3", RoundPhase.LIVE,
                rules, Map.of(currentPlayer, Team.CT), Map.of());
        snapshot.removeRoom(roomId);
        assertEquals(Decision.NOT_MANAGED, snapshot.authorize(
                new ActionRequest(currentPlayer, ActionType.GUN_FIRE, GUN_ID)).decision());
    }
}
