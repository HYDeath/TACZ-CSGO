package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.*;
import cn.yaoguang.csgoarena.shop.ArenaBuyService;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RoomSessionTeamsTest {
    private final RoomSession session = new RoomSession(UUID.randomUUID(),
            new RoomDefinition("test", "world", 1, 4, 5));

    private UUID join(Team team) {
        UUID id = UUID.randomUUID();
        session.addParticipant(id, team);
        return id;
    }

    private Match start() {
        Match match = new Match("m", session.id(), session.def().rules());
        session.setMatch(match);
        match.startNextRound("r1");
        session.beginRoundRoster("r1");
        return match;
    }

    @Test
    void eachSideHasHalfOfTheSeats() {
        UUID first = join(Team.T);
        join(Team.T);
        UUID third = UUID.randomUUID();
        assertEquals(2, session.teamCapacity());
        assertFalse(session.hasSeat(third, Team.T));
        assertTrue(session.hasSeat(third, Team.CT));
        assertTrue(session.hasSeat(first, Team.T), "a player does not block their own seat");

        join(Team.CT);
        session.addParticipant(third, Team.SPECTATOR);
        session.queueTeamForNextRound(third, Team.CT);
        assertFalse(session.hasSeat(UUID.randomUUID(), Team.CT), "the promised seat is taken");
        assertTrue(session.isFull());
    }

    @Test
    void aSeatCanBeGoneWhenTheInventoryIsSaved() {
        join(Team.T);
        join(Team.T);
        join(Team.CT);
        UUID first = join(Team.SPECTATOR);
        UUID second = join(Team.SPECTATOR);
        assertTrue(session.seatLeft(first, Team.CT) && session.seatLeft(second, Team.CT));
        session.queueTeamForNextRound(first, Team.CT);
        assertFalse(session.seatLeft(second, Team.CT));
        assertTrue(session.seatLeft(first, Team.CT), "his own promise does not stand in his way");
    }

    @Test
    void theRoomGoesToWhoeverHasBeenInItLongest() {
        UUID owner = UUID.randomUUID();
        RoomSession room = new RoomSession(UUID.randomUUID(), new RoomDefinition("test", "world", 1, 10, 5), owner);
        UUID[] guests = new UUID[5];
        room.addParticipant(owner, Team.CT);
        for (int i = 0; i < guests.length; i++) room.addParticipant(guests[i] = UUID.randomUUID(), i % 2 == 0 ? Team.T : Team.CT);
        assertTrue(room.passOwnerOn(id -> true).isEmpty(), "the owner is still there");
        // Changing the team is not coming in again, leaving and coming back is.
        room.switchTeam(guests[1], Team.T);
        room.removeParticipant(guests[0]);
        room.addParticipant(guests[0], Team.T);
        room.removeParticipant(owner);
        assertEquals(Optional.of(guests[1]), room.passOwnerOn(id -> true));
        assertTrue(room.isOwner(guests[1]) && !room.isOwner(owner));
        room.removeParticipant(guests[1]);
        assertEquals(Optional.of(guests[3]), room.passOwnerOn(id -> !id.equals(guests[2])), "whoever is offline cannot take it");
        for (UUID guest : guests) room.removeParticipant(guest);
        assertTrue(room.passOwnerOn(id -> true).isEmpty());
        assertTrue(room.ownerId().isPresent(), "an empty room is closed as the room of a player");
    }

    @Test
    void aRoomOfTheServerGetsNoOwner() {
        join(Team.T);
        assertTrue(session.passOwnerOn(id -> true).isEmpty());
        assertTrue(session.ownerId().isEmpty());
    }

    @Test
    void aTeamMissesWhoHasLeftForGood() {
        UUID stays = join(Team.T);
        UUID leaves = join(Team.T);
        UUID enemy = join(Team.CT);
        start();
        assertFalse(session.missesSomebody(Team.T));
        session.markDisconnected(leaves);
        assertFalse(session.missesSomebody(Team.T), "may still come back");
        session.swapAllTeams();
        session.removeParticipant(leaves);
        assertTrue(session.missesSomebody(Team.T), "the original team, on whatever side it plays now");
        assertFalse(session.missesSomebody(Team.CT));
        session.addParticipant(leaves, Team.CT);
        assertFalse(session.missesSomebody(Team.T), "is back");
        session.removeParticipant(enemy);
        assertTrue(session.missesSomebody(Team.CT));
        assertTrue(session.contains(stays));
    }

    @Test
    void comingBackKeepsTheTeamOfTheMatch() {
        UUID player = join(Team.T);
        join(Team.CT);
        Match match = start();
        assertEquals(Optional.of(Team.T), session.matchSide(player));
        session.removeParticipant(player);
        match.swapSides();
        assertEquals(Optional.of(Team.CT), session.matchSide(player));
        assertTrue(session.matchSide(UUID.randomUUID()).isEmpty());
    }

    @Test
    void aTeamThatLeftLosesTheMatch() {
        UUID t = join(Team.T);
        UUID ct = join(Team.CT);
        Match match = start();
        assertTrue(session.abandonedTeam().isEmpty());
        session.markDisconnected(ct);
        assertTrue(session.abandonedTeam().isEmpty(), "still within the reconnect window");
        session.removeParticipant(ct);
        assertEquals(Optional.of(Team.CT), session.abandonedTeam());
        match.forfeit(Team.CT);
        assertEquals(MatchState.FINISHED, match.state());
        assertEquals(Optional.of(Team.T), match.winner());
        session.removeParticipant(t);
        assertTrue(session.abandonedTeam().isEmpty());
    }

    @Test
    void whoeverIsLeavingGetsNothingOfTheNextRound() {
        UUID leaver = join(Team.T);
        UUID mate = join(Team.T);
        join(Team.CT);
        Match match = start();
        assertEquals(Team.T, session.playingSide(leaver));
        session.queueTeamForNextRound(leaver, Team.CT);
        session.bench(leaver);
        assertEquals(Team.SPECTATOR, session.playingSide(leaver));
        assertFalse(session.isAlive("r1", leaver));
        session.applyPendingTeams();
        match.swapSides();
        session.swapAllTeams();
        session.beginRoundRoster("r2");
        assertEquals(Team.SPECTATOR, session.playingSide(leaver));
        assertFalse(session.isAlive("r2", leaver));
        assertEquals(Team.CT, session.playingSide(mate));
        assertEquals(Optional.of(Team.CT), session.matchSide(leaver), "he still belongs to his team if he comes back");
        session.markDisconnected(mate);
        assertEquals(Team.SPECTATOR, session.playingSide(mate));
        session.bench(UUID.randomUUID());
    }

    @Test
    void aTeamWhoseLastPlayerIsLeavingHasLeft() {
        join(Team.T);
        UUID ct = join(Team.CT);
        start();
        session.bench(ct);
        assertEquals(Optional.of(Team.CT), session.abandonedTeam());
    }

    @Test
    void practisingAloneIsNotAForfeit() {
        join(Team.T);
        start();
        assertTrue(session.abandonedTeam().isEmpty());
    }

    @Test
    void dyingAfterTheRoundCostsTheEquipmentButNotThePayout() {
        UUID t = join(Team.T);
        join(Team.CT);
        start();
        session.captureRoundSurvivors();
        assertTrue(session.eliminate("r1", t));
        assertTrue(session.roundSurvivors().contains(t));
        assertFalse(session.snapshotAlive().contains(t));
    }

    @Test
    void deathmatchPlayersAreInTheFightAndCanBuyWithoutRounds() {
        RoomDefinition def = new RoomDefinition("tdm", "map", 1, 4, 50,
                RoomDefinition.GameMode.TEAM_DEATHMATCH, true, true, 0L);
        RoomSession tdm = new RoomSession(UUID.randomUUID(), def);
        UUID fighter = UUID.randomUUID();
        UUID watcher = UUID.randomUUID();
        tdm.addParticipant(fighter, Team.T);
        tdm.addParticipant(watcher, Team.SPECTATOR);
        tdm.setMatch(new Match("m1", tdm.id(), def.rules()));
        assertTrue(tdm.isAlive("tdm:m1", fighter));
        assertFalse(tdm.isAlive("tdm:m1", watcher));
        tdm.markDisconnected(fighter);
        assertFalse(tdm.isAlive("tdm:m1", fighter));

        var round = ArenaBuyService.buyRound(tdm).orElseThrow();
        assertEquals("tdm:m1", round.id());
        assertEquals(RoundPhase.LIVE, round.phase());
        assertTrue(ArenaBuyService.buyRound(session).isEmpty());
        assertEquals(Set.of(), tdm.snapshotAlive());
    }
}
