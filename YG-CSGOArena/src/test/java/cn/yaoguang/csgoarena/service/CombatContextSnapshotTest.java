package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CombatContextSnapshotTest {

    private final UUID roomId = UUID.randomUUID();
    private final UUID t = UUID.randomUUID();
    private final UUID ct = UUID.randomUUID();
    private final UUID spectator = UUID.randomUUID();
    private final MatchRules rules = MatchRules.competitive(8);

    @Test
    void publishesPlayingMembersAndSkipsSpectators() {
        var snapshot = new CombatContextSnapshot();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE, rules,
                Map.of(t, Team.T, ct, Team.CT, spectator, Team.SPECTATOR));
        assertEquals(Team.T, snapshot.contextFor(t).orElseThrow().team());
        assertTrue(snapshot.contextFor(t).orElseThrow().live());
        assertTrue(snapshot.contextFor(spectator).isEmpty(), "spectators publish no context");
    }

    @Test
    void deadCombatantPublishesNonAliveContext() {
        var snapshot = new CombatContextSnapshot();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE, rules,
                Map.of(t, Team.T), Map.of(t, Boolean.FALSE));
        assertTrue(snapshot.contextFor(t).orElseThrow().live());
        assertFalse(snapshot.contextFor(t).orElseThrow().combatantAlive());
    }

    @Test
    void freezePhasePublishesNonLiveContext() {
        var snapshot = new CombatContextSnapshot();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.FREEZE, rules,
                Map.of(t, Team.T));
        assertFalse(snapshot.contextFor(t).orElseThrow().live());
    }

    @Test
    void decidedRoundLingerStillPublishesLiveCombat() {
        var snapshot = new CombatContextSnapshot();
        snapshot.publishRoom(roomId, RoomState.ROUND_END, "match-1", "round-1", RoundPhase.ENDED, rules,
                Map.of(t, Team.T));
        assertTrue(snapshot.contextFor(t).orElseThrow().live());
    }

    @Test
    void whatSomebodyThrewStillHurtsAfterTheyLeft() {
        var snapshot = new CombatContextSnapshot();
        var fire = CombatRuleEngine.DamageKind.FIRE;
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE, rules, Map.of(t, Team.T, ct, Team.CT));
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE, rules, Map.of(ct, Team.CT));
        assertTrue(snapshot.contextFor(t).isEmpty());
        assertEquals(Team.T, snapshot.attackerFor(t, ct, fire).orElseThrow().team());
        assertEquals(CombatRuleEngine.Decision.ALLOW, CombatRuleEngine.decide(snapshot.attackerFor(t, ct, fire).orElse(null),
                snapshot.contextFor(ct).orElse(null), false, fire));
        assertTrue(snapshot.attackerFor(t, ct, CombatRuleEngine.DamageKind.GUN).isEmpty(), "only what was thrown");
        assertTrue(snapshot.attackerFor(t, UUID.randomUUID(), fire).isEmpty(), "nobody outside of the match");
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-2", RoundPhase.LIVE, rules, Map.of(ct, Team.CT));
        assertTrue(snapshot.attackerFor(t, ct, fire).isEmpty(), "not in the next round");
    }

    @Test
    void somebodyTakenOutByNameIsRememberedToo() {
        var snapshot = new CombatContextSnapshot();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE, rules, Map.of(t, Team.T, ct, Team.CT));
        snapshot.removePlayer(t);
        assertEquals(Team.T, snapshot.attackerFor(t, ct, CombatRuleEngine.DamageKind.GRENADE).orElseThrow().team());
        snapshot.removeRoom(roomId);
        assertTrue(snapshot.attackerFor(t, ct, CombatRuleEngine.DamageKind.GRENADE).isEmpty());
    }

    @Test
    void aGrenadeThrownAfterLeavingIsNotOfTheMatch() {
        var snapshot = new CombatContextSnapshot();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE, rules, Map.of(t, Team.T, ct, Team.CT));
        snapshot.removePlayer(t);
        snapshot.threwOutside(t);
        assertTrue(snapshot.attackerFor(t, ct, CombatRuleEngine.DamageKind.GRENADE).isEmpty());
        assertTrue(snapshot.attackerFor(t, ct, CombatRuleEngine.DamageKind.FIRE).isEmpty());
    }

    @Test
    void publishingWithoutMatchClearsRoomMembers() {
        var snapshot = new CombatContextSnapshot();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE, rules,
                Map.of(t, Team.T));
        snapshot.publishRoom(roomId, RoomState.FINISHED, null, null, RoundPhase.ENDED, rules,
                Map.of(t, Team.T));
        assertTrue(snapshot.contextFor(t).isEmpty(), "no match means no combat context");
    }

    @Test
    void removeRoomAndRemovePlayerClearContexts() {
        var snapshot = new CombatContextSnapshot();
        snapshot.publishRoom(roomId, RoomState.LIVE, "match-1", "round-1", RoundPhase.LIVE, rules,
                Map.of(t, Team.T, ct, Team.CT));
        snapshot.removePlayer(t);
        assertTrue(snapshot.contextFor(t).isEmpty());
        snapshot.removeRoom(roomId);
        assertTrue(snapshot.contextFor(ct).isEmpty());
    }

    @Test
    void rejectsInvalidCombatContextFields() {
        assertThrows(NullPointerException.class, () -> new CombatContextService.CombatContext(
                roomId, "match", null, true, true, Team.T, rules));
        assertThrows(IllegalArgumentException.class, () -> new CombatContextService.CombatContext(
                roomId, "match", " ", true, true, Team.T, rules));
        assertThrows(IllegalArgumentException.class, () -> new CombatContextService.CombatContext(
                roomId, " ", "round", true, true, Team.T, rules));
        assertThrows(IllegalArgumentException.class, () -> new CombatContextService.CombatContext(
                roomId, "match", "round", true, true, Team.SPECTATOR, rules));
        assertThrows(NullPointerException.class, () -> new CombatContextService.CombatContext(
                roomId, "match", "round", true, true, Team.T, null));
    }
}
