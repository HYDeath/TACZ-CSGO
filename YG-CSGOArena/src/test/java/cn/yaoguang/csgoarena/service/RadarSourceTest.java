package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RadarSourceTest {
    @Test
    void whoeverWaitsForTheNextRoundHasTheViewOfHisSideOnly() {
        RoomSession session = new RoomSession(UUID.randomUUID(), new RoomDefinition("de_test", "world", 2, 10, 5));
        session.setMatch(new Match("match", session.id(), session.def().rules()));
        UUID playing = UUID.randomUUID();
        UUID waiting = UUID.randomUUID();
        UUID watching = UUID.randomUUID();
        UUID gone = UUID.randomUUID();
        session.addParticipant(playing, Team.CT);
        session.addParticipant(waiting, Team.SPECTATOR);
        session.queueTeamForNextRound(waiting, Team.T);
        session.addParticipant(watching, Team.SPECTATOR);
        session.addParticipant(gone, Team.T);
        session.markDisconnected(gone);
        List<RadarSource.Member> members = new RadarSource(null, null, null, null, null).now(session).members();
        assertEquals(3, members.size());
        assertEquals(Team.CT, team(members, playing));
        assertEquals(Team.T, team(members, waiting));
        assertEquals(Team.SPECTATOR, team(members, watching));
        assertEquals(List.of(false), members.stream().filter(member -> member.id().equals(waiting)).map(RadarSource.Member::alive).toList());
    }

    private static Team team(List<RadarSource.Member> members, UUID id) {
        return members.stream().filter(member -> member.id().equals(id)).findFirst().orElseThrow().team();
    }
}
