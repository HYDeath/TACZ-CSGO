package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.ChatChannelPolicy.Member;
import cn.yaoguang.csgoarena.service.ChatChannelPolicy.Scope;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChatChannelPolicyTest {

    private final UUID room = UUID.randomUUID();
    private final UUID otherRoom = UUID.randomUUID();

    private Member t(boolean live) { return new Member(room, Team.T, live, false); }
    private Member ct(boolean live) { return new Member(room, Team.CT, live, false); }
    private Member spectator() { return new Member(room, Team.SPECTATOR, true, false); }
    private Member outsider() { return new Member(null, null, false, false); }
    private Member admin() { return new Member(null, null, false, true); }

    @Test
    void liveTeamMemberTalksToTeamByDefault() {
        assertEquals(Scope.TEAM, ChatChannelPolicy.outgoingScope(t(true), false));
    }

    @Test
    void publicPrefixLobbyAndSpectatorsUseRoomPublic() {
        assertEquals(Scope.ROOM_PUBLIC, ChatChannelPolicy.outgoingScope(t(true), true));
        assertEquals(Scope.ROOM_PUBLIC, ChatChannelPolicy.outgoingScope(t(false), false));
        assertEquals(Scope.ROOM_PUBLIC, ChatChannelPolicy.outgoingScope(
                new Member(room, Team.SPECTATOR, false, false), false), "before the match everybody hears a watcher");
    }

    @Test
    void theLivingNeverHearWhatWatchersAndDeadEnemiesSay() {
        Member dead = new Member(room, Team.T, true, false, true);
        assertEquals(Scope.OUT_OF_ROUND, ChatChannelPolicy.outgoingScope(spectator(), false));
        assertEquals(Scope.OUT_OF_ROUND, ChatChannelPolicy.outgoingScope(dead, true));
        assertEquals(Scope.TEAM, ChatChannelPolicy.outgoingScope(dead, false), "the dead still talk to their team");
        assertFalse(ChatChannelPolicy.canReceive(Scope.OUT_OF_ROUND, spectator(), ct(true)));
        assertTrue(ChatChannelPolicy.canReceive(Scope.OUT_OF_ROUND, spectator(), dead));
        assertTrue(ChatChannelPolicy.canReceive(Scope.OUT_OF_ROUND, dead, spectator()));
        assertFalse(ChatChannelPolicy.canReceive(Scope.OUT_OF_ROUND, dead, outsider()));
    }

    @Test
    void outsiderTalksGlobally() {
        assertEquals(Scope.GLOBAL, ChatChannelPolicy.outgoingScope(outsider(), false));
    }

    @Test
    void teamChannelReachesOnlySameRoomSameTeam() {
        Member sender = t(true);
        assertTrue(ChatChannelPolicy.canReceive(Scope.TEAM, sender, t(true)));
        assertFalse(ChatChannelPolicy.canReceive(Scope.TEAM, sender, ct(true)), "敌队不可见");
        assertFalse(ChatChannelPolicy.canReceive(Scope.TEAM, sender, spectator()), "旁观者只看公开频道");
        assertFalse(ChatChannelPolicy.canReceive(Scope.TEAM, sender,
                new Member(otherRoom, Team.T, true, false)), "跨房间不可见");
        assertFalse(ChatChannelPolicy.canReceive(Scope.TEAM, sender, outsider()));
        assertTrue(ChatChannelPolicy.canReceive(Scope.TEAM, sender, admin()), "管理员可见双方频道");
    }

    @Test
    void roomPublicReachesWholeRoomIncludingSpectators() {
        Member sender = t(true);
        assertTrue(ChatChannelPolicy.canReceive(Scope.ROOM_PUBLIC, sender, ct(true)));
        assertTrue(ChatChannelPolicy.canReceive(Scope.ROOM_PUBLIC, sender, spectator()));
        assertFalse(ChatChannelPolicy.canReceive(Scope.ROOM_PUBLIC, sender, outsider()));
        assertFalse(ChatChannelPolicy.canReceive(Scope.ROOM_PUBLIC, sender,
                new Member(otherRoom, Team.T, true, false)));
        assertTrue(ChatChannelPolicy.canReceive(Scope.ROOM_PUBLIC, sender, admin()));
    }

    @Test
    void globalChatNeverLeaksIntoLiveMatch() {
        Member sender = outsider();
        assertTrue(ChatChannelPolicy.canReceive(Scope.GLOBAL, sender, outsider()));
        assertTrue(ChatChannelPolicy.canReceive(Scope.GLOBAL, sender, t(false)), "大厅房间仍可见全局");
        assertFalse(ChatChannelPolicy.canReceive(Scope.GLOBAL, sender, t(true)), "比赛中屏蔽全局聊天");
        assertTrue(ChatChannelPolicy.canReceive(Scope.GLOBAL, sender,
                new Member(room, Team.T, true, true)), "管理员不受屏蔽");
    }
}
