package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundEndTimingTest {

    @Test
    void bombExplodeWaitsElevenSecondsThenNextRound() {
        assertEquals(11 * 20L, RoundEndTiming.lingerTicks(RoundEndReason.BOMB_EXPLODED, false, 0));
        assertEquals(1L, RoundEndTiming.AFTER_EXPLODE_LINGER_FINISH_TICKS);
        assertEquals(1L, RoundEndTiming.AFTER_DEFUSE_LINGER_FINISH_TICKS);
        assertEquals(20L, RoundEndTiming.winSoundDelayTicks(RoundEndReason.BOMB_EXPLODED));
        assertEquals(RoundEndTiming.T_WIN, RoundEndTiming.winSoundKey(RoundEndReason.BOMB_EXPLODED));
    }

    @Test
    void otherCsgoEndingsPlayMatchingAnnouncer() {
        assertEquals(4 * 20L, RoundEndTiming.lingerTicks(RoundEndReason.TIME_EXPIRED, false, 0));
        assertEquals(4 * 20L + RoundEndTiming.DEFUSED_LINE_TICKS, RoundEndTiming.lingerTicks(RoundEndReason.BOMB_DEFUSED, false, 0));
        assertEquals(9 * 20L, RoundEndTiming.lingerTicks(RoundEndReason.T_ELIMINATED, false, 0));
        assertEquals(9 * 20L, RoundEndTiming.lingerTicks(RoundEndReason.CT_ELIMINATED, false, 0));
        assertEquals(RoundEndTiming.CT_WIN, RoundEndTiming.winSoundKey(RoundEndReason.BOMB_DEFUSED));
        assertEquals(RoundEndTiming.CT_WIN, RoundEndTiming.winSoundKey(RoundEndReason.T_ELIMINATED));
        assertEquals(RoundEndTiming.CT_WIN, RoundEndTiming.winSoundKey(RoundEndReason.TIME_EXPIRED));
        assertEquals(RoundEndTiming.T_WIN, RoundEndTiming.winSoundKey(RoundEndReason.CT_ELIMINATED));
        assertNull(RoundEndTiming.winSoundKey(RoundEndReason.ADMIN));
        assertEquals(RoundEndTiming.MATCH_END_TICKS, RoundEndTiming.lingerTicks(RoundEndReason.BOMB_EXPLODED, true, 0));
    }

    /** The win must not talk into the line about the defuse, and both must fit into CS2's pause. */
    @Test
    void theWinWaitsForTheDefuseLine() throws java.io.IOException {
        long win = RoundEndTiming.winSoundDelayTicks(RoundEndReason.BOMB_DEFUSED);
        for (String client : new String[]{"TACZ-Refabricated-26.3", "TACZ-Refabricated-26.1.2"}) {
            var sounds = java.nio.file.Path.of("..", client, "src/main/resources/assets/tacz/sounds/csgo");
            if (!java.nio.file.Files.exists(sounds.resolve("c4_defused.ogg"))) continue;
            double line = seconds(sounds.resolve("c4_defused.ogg"));
            assertTrue(win / 20.0 >= line && win / 20.0 <= line + 0.5, "the line takes " + line + " s, the win comes after " + win + " ticks");
            assertTrue(win / 20.0 + seconds(sounds.resolve("counter_terrorists_win.ogg")) < 7.0);
        }
    }

    /** Length of a Vorbis file: the position of its last page over the rate in its first one. */
    private static double seconds(java.nio.file.Path ogg) throws java.io.IOException {
        var bytes = java.nio.ByteBuffer.wrap(java.nio.file.Files.readAllBytes(ogg)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int last = 0;
        for (int i = 0; i + 14 < bytes.capacity(); i++) if (bytes.getInt(i) == 0x5367674F) last = i;
        int vorbis = 28;
        return bytes.getLong(last + 6) / (double) bytes.getInt(vorbis + 12);
    }

    /** mp_round_restart_delay 7 in gamemode_competitive.cfg, whatever ended the round. */
    @Test
    void cs2WaitsSevenSecondsAfterEveryRound() {
        int cs2 = cn.yaoguang.csgoarena.domain.RoomRule.ROUND_END_TIME.standard(
                cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL);
        for (RoundEndReason reason : RoundEndReason.values()) {
            assertEquals(7 * 20L, RoundEndTiming.lingerTicks(reason, false, cs2), reason.name());
        }
        assertEquals(RoundEndTiming.MATCH_END_TICKS, RoundEndTiming.lingerTicks(RoundEndReason.TIME_EXPIRED, true, cs2));
    }
}
