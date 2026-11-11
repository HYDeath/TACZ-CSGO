package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RoundEndTimingTest {

    @Test
    void bombExplodeWaitsElevenSecondsThenNextRound() {
        assertEquals(11 * 20L, RoundEndTiming.lingerTicks(RoundEndReason.BOMB_EXPLODED, false));
        assertEquals(1L, RoundEndTiming.AFTER_EXPLODE_LINGER_FINISH_TICKS);
        assertEquals(1L, RoundEndTiming.AFTER_DEFUSE_LINGER_FINISH_TICKS);
        assertEquals(20L, RoundEndTiming.winSoundDelayTicks(RoundEndReason.BOMB_EXPLODED));
        assertEquals(RoundEndTiming.T_WIN, RoundEndTiming.winSoundKey(RoundEndReason.BOMB_EXPLODED));
    }

    @Test
    void otherCsgoEndingsPlayMatchingAnnouncer() {
        assertEquals(4 * 20L, RoundEndTiming.lingerTicks(RoundEndReason.BOMB_DEFUSED, false));
        assertEquals(9 * 20L, RoundEndTiming.lingerTicks(RoundEndReason.T_ELIMINATED, false));
        assertEquals(9 * 20L, RoundEndTiming.lingerTicks(RoundEndReason.CT_ELIMINATED, false));
        assertEquals(RoundEndTiming.CT_WIN, RoundEndTiming.winSoundKey(RoundEndReason.BOMB_DEFUSED));
        assertEquals(RoundEndTiming.CT_WIN, RoundEndTiming.winSoundKey(RoundEndReason.T_ELIMINATED));
        assertEquals(RoundEndTiming.CT_WIN, RoundEndTiming.winSoundKey(RoundEndReason.TIME_EXPIRED));
        assertEquals(RoundEndTiming.T_WIN, RoundEndTiming.winSoundKey(RoundEndReason.CT_ELIMINATED));
        assertNull(RoundEndTiming.winSoundKey(RoundEndReason.ADMIN));
        assertEquals(RoundEndTiming.MATCH_END_TICKS, RoundEndTiming.lingerTicks(RoundEndReason.BOMB_EXPLODED, true));
    }
}
