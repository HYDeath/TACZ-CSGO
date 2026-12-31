package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RoomSessionGenerationTest {
    @Test
    void midJoinerEarnsRewardsForTheTeamOfTheSideTheyJoined() {
        RoomSession session = new RoomSession(UUID.randomUUID(), new RoomDefinition("test", "world", 1, 4, 5));
        var match = new cn.yaoguang.csgoarena.domain.Match("m", session.id(), session.def().rules());
        session.setMatch(match);
        match.swapSides();
        UUID player = UUID.randomUUID();
        session.addParticipant(player, Team.SPECTATOR);
        session.queueTeamForNextRound(player, Team.CT);
        session.applyPendingTeams();
        session.commitRound();

        var joined = session.participant(player).orElseThrow();
        assertEquals(Team.CT, joined.team());
        assertEquals(Team.T, joined.rewardState().team(), "after the swap the original T plays CT");
        assertTrue(joined.rewardState().receivesReward());
    }

    @Test
    void leavingOverHalfTimeDoesNotSaveTheMoney() {
        RoomSession session = new RoomSession(UUID.randomUUID(), new RoomDefinition("test", "world", 1, 4, 5));
        var economy = new cn.yaoguang.csgoarena.economy.MatchEconomy(
                cn.yaoguang.csgoarena.economy.EconomyConfig.defaults());
        UUID away = UUID.randomUUID();
        UUID removed = UUID.randomUUID();
        session.addParticipant(away, Team.T);
        economy.add(away, 9000);
        economy.add(removed, 9000);
        session.markDisconnected(away);

        economy.resetForHalf(session, 800);

        assertEquals(800, economy.balance(away));
        assertEquals(800, economy.balance(removed));
    }

    @Test
    void reconnectInvalidatesOlderDisconnectTimeoutGeneration() throws Exception {
        RoomDefinition definition = new RoomDefinition("test", "world", 1, 4, 5);
        RoomSession session = new RoomSession(UUID.randomUUID(), definition);
        UUID player = UUID.randomUUID();
        session.addParticipant(player, Team.T);

        long first = session.markDisconnectedAndGetGeneration(player);
        assertTrue(first > 0);
        session.markReconnected(player);
        long second = session.markDisconnectedAndGetGeneration(player);

        assertNotEquals(first, second);
        assertFalse(session.isDisconnectedGeneration(player, first));
        assertTrue(session.isDisconnectedGeneration(player, second));
    }

    @Test
    void fieldEnteredSurvivesRoundEndAndClearsInLobby() {
        RoomDefinition definition = new RoomDefinition("test", "world", 1, 4, 5);
        RoomSession session = new RoomSession(UUID.randomUUID(), definition);
        UUID player = UUID.randomUUID();
        session.addParticipant(player, Team.T);
        session.setState(RoomState.STARTING);
        session.markFieldEntered(player);
        session.setState(RoomState.LIVE);
        session.beginRoundRoster("round-1");
        session.setState(RoomState.ROUND_END);
        assertTrue(session.hasEnteredField(player));

        session.setState(RoomState.LOBBY);
        assertFalse(session.hasEnteredField(player));
    }

    @Test
    void initialFieldReadySurvivesRoundEndAndClearsInLobby() {
        RoomDefinition definition = new RoomDefinition("test", "world", 1, 4, 5);
        RoomSession session = new RoomSession(UUID.randomUUID(), definition);
        session.setState(RoomState.STARTING);
        session.markInitialFieldReady();
        session.setState(RoomState.LIVE);
        session.setState(RoomState.ROUND_END);
        assertTrue(session.initialFieldReady());

        session.setState(RoomState.LOBBY);
        assertFalse(session.initialFieldReady());
    }

    @Test
    void oneReadyCombatantIsAllReadyEvenIfMinPlayersIsTwo() {
        RoomDefinition definition = new RoomDefinition("test", "world", 2, 4, 5);
        RoomSession session = new RoomSession(UUID.randomUUID(), definition);
        UUID player = UUID.randomUUID();
        session.addParticipant(player, Team.T);
        assertFalse(session.allReady());
        session.setReady(player, true);
        assertTrue(session.allReady());
        assertTrue(session.unreadyCombatants().isEmpty());
    }

    @Test
    void removeParticipantDropsQueuedMidJoinTeam() {
        RoomDefinition definition = new RoomDefinition("test", "world", 1, 4, 5);
        RoomSession session = new RoomSession(UUID.randomUUID(), definition);
        UUID player = UUID.randomUUID();
        session.addParticipant(player, Team.SPECTATOR);
        session.queueTeamForNextRound(player, Team.T);
        session.removeParticipant(player);
        session.addParticipant(player, Team.SPECTATOR);
        session.applyPendingTeams();
        assertEquals(Team.SPECTATOR, session.participant(player).orElseThrow().team());
    }

    @Test
    void unreadyCombatantsSkipSpectatorsAndListHoldouts() {
        RoomDefinition definition = new RoomDefinition("test", "world", 2, 4, 5);
        RoomSession session = new RoomSession(UUID.randomUUID(), definition);
        UUID ready = UUID.randomUUID();
        UUID holdout = UUID.randomUUID();
        UUID spectator = UUID.randomUUID();
        session.addParticipant(ready, Team.T);
        session.addParticipant(holdout, Team.CT);
        session.addParticipant(spectator, Team.SPECTATOR);
        session.setReady(ready, true);
        assertEquals(List.of(holdout), session.unreadyCombatants());
        assertFalse(session.allReady());
    }
}
