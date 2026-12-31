package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundEndReason;

/**
 * Post-round linger and CS2 announcer keys.
 *
 * <p>A room waits as long as CS2 does, whatever ended the round. It can choose to wait for the
 * music instead: the planted fuse track is 51 seconds, with the explosion at 40 and the win line
 * at 41, so 11 seconds; 9 after an elimination and 4 after everything else, plus the line that
 * the bomb has been defused.
 */
public final class RoundEndTiming {
    public static final long DEFAULT_LINGER_TICKS = 4 * 20L;
    public static final long ELIMINATION_EXTRA_TICKS = 5 * 20L;
    public static final long BOMB_EXPLODE_LINGER_TICKS = 11 * 20L;
    /** After a combat linger, finishRound only needs one tick before freeze. */
    public static final long AFTER_EXPLODE_LINGER_FINISH_TICKS = 1L;
    public static final long AFTER_DEFUSE_LINGER_FINISH_TICKS = 1L;
    public static final long MATCH_END_TICKS = 12 * 20L;
    /** How long the result of the last round shows before the one of the match. */
    public static final long ROUND_RESULT_TICKS = 4 * 20L;
    public static final long T_WIN_AFTER_EXPLODE_TICKS = 20L;
    /** The line "the bomb has been defused" comes first; the win follows when it is over. As long as c4_defused.ogg. */
    public static final long DEFUSED_LINE_TICKS = 39L;

    public static final String C4_DEFUSED = "tacz:csgo.c4_defused";
    public static final String T_WIN = "tacz:csgo.terrorists_win";
    public static final String CT_WIN = "tacz:csgo.counter_terrorists_win";

    private RoundEndTiming() {
    }

    /** @param seconds what the room has set, 0 for the length of the music */
    public static long lingerTicks(RoundEndReason reason, boolean matchOver, int seconds) {
        if (matchOver) return MATCH_END_TICKS;
        if (seconds > 0) return seconds * 20L;
        if (reason == RoundEndReason.BOMB_EXPLODED) return BOMB_EXPLODE_LINGER_TICKS;
        if (reason == RoundEndReason.CT_ELIMINATED || reason == RoundEndReason.T_ELIMINATED) {
            return DEFAULT_LINGER_TICKS + ELIMINATION_EXTRA_TICKS;
        }
        return DEFAULT_LINGER_TICKS + (reason == RoundEndReason.BOMB_DEFUSED ? DEFUSED_LINE_TICKS : 0L);
    }

    public static String winSoundKey(RoundEndReason reason) {
        if (reason == null) return null;
        return switch (reason) {
            case BOMB_EXPLODED, CT_ELIMINATED -> T_WIN;
            case BOMB_DEFUSED, T_ELIMINATED, TIME_EXPIRED -> CT_WIN;
            default -> null;
        };
    }

    public static long winSoundDelayTicks(RoundEndReason reason) {
        if (reason == RoundEndReason.BOMB_EXPLODED) return T_WIN_AFTER_EXPLODE_TICKS;
        return reason == RoundEndReason.BOMB_DEFUSED ? DEFUSED_LINE_TICKS : 1L;
    }
}
