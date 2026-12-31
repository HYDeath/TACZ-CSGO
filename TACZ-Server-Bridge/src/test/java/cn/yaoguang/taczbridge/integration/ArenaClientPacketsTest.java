package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.KillFeedEntry;
import cn.yaoguang.csgoarena.domain.MatchResult;
import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.RoundResult;
import cn.yaoguang.csgoarena.domain.Team;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The byte order the client reads in the ServerMessageCsgo packets. */
class ArenaClientPacketsTest {
    private static final UUID ID = new UUID(1L, 2L);

    private static int varInt(ByteBuf buf) {
        int value = 0;
        for (int shift = 0; ; shift += 7) {
            byte part = buf.readByte();
            value |= (part & 0x7f) << shift;
            if (part >= 0) return value;
        }
    }

    private static String text(ByteBuf buf) {
        return buf.readCharSequence(varInt(buf), StandardCharsets.UTF_8).toString();
    }

    @Test
    void roundResult() {
        ByteBuf buf = Unpooled.wrappedBuffer(ArenaClientService.encodeRoundResult(new RoundResult(Team.CT, RoundEndReason.BOMB_DEFUSED,
                new RoundResult.Best(ID, "hero", Team.CT, RoundResult.Why.KILLS, 3, "cs2_wt:awp"))));
        for (int expected : new int[]{1, 0, 1, 2, 1}) assertEquals(expected, buf.readByte());
        assertEquals(ID, new UUID(buf.readLong(), buf.readLong()));
        assertEquals("hero", text(buf));
        assertEquals(0, buf.readByte());
        assertEquals(3, varInt(buf));
        assertEquals("cs2_wt:awp", text(buf));
        assertFalse(buf.isReadable());
        buf = Unpooled.wrappedBuffer(ArenaClientService.encodeRoundResult(new RoundResult(Team.T, RoundEndReason.CT_ELIMINATED, null)));
        for (int expected : new int[]{1, 0, 0, 0, 3}) assertEquals(expected, buf.readByte());
        assertFalse(buf.isReadable());
    }

    @Test
    void matchResult() {
        ByteBuf buf = Unpooled.wrappedBuffer(ArenaClientService.encodeMatchResult(new MatchResult(Team.T, Team.CT, 9, 13, 12,
                List.of(new MatchResult.Honor(ID, "best", Team.CT, MatchResult.Title.BEST, 24, 4711), new MatchResult.Honor(ID, "other", Team.CT, MatchResult.Title.ASSISTS, 200, MatchResult.OFFLINE)), true,
                new MatchResult.Own(200, 15, 0, 90, 112, 560L, -1_000L))));
        for (int expected : new int[]{1, 1, 1, 0, 9, 13, 12, 2, 1}) assertEquals(expected, buf.readByte());
        assertEquals(ID, new UUID(buf.readLong(), buf.readLong()));
        assertEquals("best", text(buf));
        assertEquals(0, buf.readByte());
        assertEquals(24, varInt(buf));
        assertEquals(1, buf.readByte());
        buf.skipBytes(16);
        assertEquals("other", text(buf));
        assertEquals(3, buf.readByte());
        assertEquals(200, varInt(buf));
        assertTrue(buf.readBoolean());
        for (int expected : new int[]{200, 15, 0, 90, 112}) assertEquals(expected, varInt(buf));
        assertTrue(buf.readBoolean());
        assertEquals(560L, buf.readLong());
        assertEquals(-1_000L, buf.readLong());
        assertEquals(4711, buf.readInt());
        assertEquals(-1, buf.readInt());
        assertTrue(buf.readBoolean());
        assertFalse(buf.isReadable());
        buf = Unpooled.wrappedBuffer(ArenaClientService.encodeMatchResult(new MatchResult(Team.SPECTATOR, null, 12, 12, 0, List.of(), false, null)));
        for (int expected : new int[]{1, 1, 2, 2, 12, 12, 0, 0, 0, 0}) assertEquals(expected, buf.readByte());
        assertFalse(buf.isReadable());
    }

    @Test
    void killWithoutAssister() {
        ByteBuf buf = Unpooled.wrappedBuffer(ArenaClientService.encodeKill(new KillFeedEntry(
                new KillFeedEntry.Person(ID, "killer", Team.T), null, new KillFeedEntry.Person(ID, "victim", Team.CT),
                "cs2_wt:awp", "AWP", KillFeedEntry.NO_SCOPE | KillFeedEntry.SMOKE)));
        assertEquals(1, varInt(buf));
        assertEquals(12, varInt(buf));
        assertEquals("cs2_wt:awp", text(buf));
        assertEquals("AWP", text(buf));
        assertEquals(1, buf.readByte());
        assertEquals(ID, new UUID(buf.readLong(), buf.readLong()));
        assertEquals("victim", text(buf));
        assertEquals(0, buf.readByte());
        assertEquals(ID, new UUID(buf.readLong(), buf.readLong()));
        assertEquals("killer", text(buf));
        assertEquals(3, buf.readByte());
        assertFalse(buf.isReadable());
    }

    @Test
    void roomWithARule() {
        var view = new cn.yaoguang.csgoarena.domain.RoomView("map:dust2", "dust2", cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL, "note",
                true, false, true, java.util.List.of(new cn.yaoguang.csgoarena.domain.RoomView.Member(ID, "me", Team.CT, true, false, true, true)),
                java.util.List.of(new cn.yaoguang.csgoarena.domain.RoomView.Rule(cn.yaoguang.csgoarena.domain.RoomRule.START_ARMOR, 0, 2, true)));
        ByteBuf buf = Unpooled.wrappedBuffer(ArenaClientService.encodeRoom(view, true));
        assertEquals(1, varInt(buf));
        assertEquals(true, buf.readBoolean());
        for (String expected : new String[]{"map:dust2", "dust2", "DEFUSAL", "note"}) assertEquals(expected, text(buf));
        assertEquals(1 | 4, buf.readByte());
        assertEquals(1, varInt(buf));
        assertEquals(ID, new UUID(buf.readLong(), buf.readLong()));
        assertEquals("me", text(buf));
        assertEquals(1 | 4 | 16 | 32, buf.readByte());
        assertEquals(1, varInt(buf));
        for (String expected : new String[]{"start-armor", "每回合送护甲", "玩家", cn.yaoguang.csgoarena.domain.RoomRule.START_ARMOR.hint()}) {
            assertEquals(expected, text(buf));
        }
        assertEquals(8, buf.readByte());
        assertEquals(3, varInt(buf));
        for (String expected : new String[]{"不送", "防弹衣", "防弹衣和头盔", ""}) assertEquals(expected, text(buf));
        for (int expected : new int[]{0, 2, 1, 0, 2}) assertEquals(expected, varInt(buf));
        assertEquals(true, buf.readBoolean());
        assertFalse(buf.isReadable());
    }

    @Test
    void noRoomHasNoScope() {
        ByteBuf buf = Unpooled.wrappedBuffer(ArenaClientService.encodeRoom(cn.yaoguang.csgoarena.domain.RoomView.NONE, false));
        assertEquals(1, varInt(buf));
        assertFalse(buf.readBoolean());
        assertEquals("", text(buf));
    }

    @Test
    void matchDetails() {
        ByteBuf buf = Unpooled.wrappedBuffer(ArenaClientService.encodeMatchDetails(
                new cn.yaoguang.csgoarena.domain.MatchDetailsSnapshot(1900, 16000, 20, 115, true)));
        for (int expected : new int[]{2, 1900, 16000, 20, 115, 1}) assertEquals(expected, varInt(buf));
        assertFalse(buf.isReadable());
    }

    /** The client's CallsWireTest reads the same bytes. */
    @Test
    void calls() {
        var vote = new cn.yaoguang.csgoarena.domain.MatchCallsSnapshot.Vote(cn.yaoguang.csgoarena.domain.TeamVote.Issue.KICK, "Steve", "Alex", 2, 3, 11, 1);
        org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[]{2, 3, 1, 24, 2, 0, 0, 11, 3, 5, 'S', 't', 'e', 'v', 'e', 4, 'A', 'l', 'e', 'x', 2, 3, 11, 1},
                ArenaClientService.encodeCalls(new cn.yaoguang.csgoarena.domain.MatchCallsSnapshot(cn.yaoguang.csgoarena.domain.MatchCalls.Break.TIMEOUT,
                        Team.CT, 24, 2, 0, Team.T, true, true, false, true, vote)));
        org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[]{2, 1, 2, 15, 0, 0, 2, 4, 0},
                ArenaClientService.encodeCalls(new cn.yaoguang.csgoarena.domain.MatchCallsSnapshot(cn.yaoguang.csgoarena.domain.MatchCalls.Break.WARMUP,
                        Team.SPECTATOR, 15, 0, 0, Team.SPECTATOR, false, false, true, false, null)));
    }

    /** The client's DamageWireTest reads the same bytes. */
    @Test
    void damageReport() {
        org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[]{1, 1, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0, 0, 0, 0, 4, 97, 3, (byte) 200, 1, 2},
                ArenaClientService.encodeDamageReport(1, new cn.yaoguang.csgoarena.domain.DamageReport(java.util.List.of(
                        new cn.yaoguang.csgoarena.domain.DamageReport.Line(new java.util.UUID(3L, 4L), 97, 3, 200, 2)))));
        org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[]{2, 0}, ArenaClientService.encodeDamageReport(2, cn.yaoguang.csgoarena.domain.DamageReport.NONE));
    }

    @Test
    void shopDetails() {
        ByteBuf buf = Unpooled.wrappedBuffer(ArenaClientService.encodeShopDetails(java.util.Map.of("cs2_wt:awp", 100)));
        assertEquals(1, varInt(buf));
        assertEquals(1, varInt(buf));
        assertEquals("cs2_wt:awp", text(buf));
        assertEquals(100, varInt(buf));
        assertFalse(buf.isReadable());
    }

    @Test
    void sentOnlyWhenChanged() {
        LastSent last = new LastSent();
        Object connection = new Object();
        assertTrue(last.changed(connection, ID, "a", new byte[]{1}));
        assertFalse(last.changed(connection, ID, "a", new byte[]{1}));
        assertTrue(last.changed(connection, ID, "b", new byte[]{1}));
        assertTrue(last.changed(connection, ID, "a", new byte[]{2}));
        assertTrue(last.changed(new Object(), ID, "a", new byte[]{2}), "after a reconnect");
        assertTrue(last.changed(connection, ID, "a", new byte[]{2}));
        last.forget(ID);
        assertTrue(last.changed(connection, ID, "a", new byte[]{2}), "after the client cleared");
    }

    @Test
    void refunds() {
        ByteBuf buf = Unpooled.wrappedBuffer(ArenaClientService.encodeRefunds(java.util.Map.of("cs2_wt:awp", 4750)));
        assertEquals(1, varInt(buf));
        assertEquals(1, varInt(buf));
        assertEquals("cs2_wt:awp", text(buf));
        assertEquals(4750, varInt(buf));
        assertFalse(buf.isReadable());
    }
}
