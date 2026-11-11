package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundEndReason;

/**
 * Post-round linger and CS2 announcer keys.
 *
 * <p>The planted fuse track is 51 seconds: explode SFX at 40s, T-win at 41s,
 * next round at 51s. Elimination wins wait an extra 5s after the announcer.
 * Other endings play the matching win line then wait ~4s.
 */
public final class RoundEndTiming {
    public static final long DEFAULT_LINGER_TICKS = 4 * 20L;
    public static final long ELIMINATION_EXTRA_TICKS = 5 * 20L;
    public static final long BOMB_EXPLODE_LINGER_TICKS = 11 * 20L;
    /** After a combat linger, finishRound only needs one tick before freeze. */
    public static final long AFTER_EXPLODE_LINGER_FINISH_TICKS = 1L;
    public static final long AFTER_DEFUSE_LINGER_FINISH_TICKS = 1L;
    public static final long MATCH_END_TICKS = 12 * 20L;
    public static final long T_WIN_AFTER_EXPLODE_TICKS = 20L;

    public static final String T_WIN = "tacz:csgo.terrorists_win";
    public static final String CT_WIN = "tacz:csgo.counter_terrorists_win";

    private RoundEndTiming() {
    }

    public static long lingerTicks(RoundEndReason reason, boolean matchOver) {
        if (matchOver) return MATCH_END_TICKS;
        if (reason == RoundEndReason.BOMB_EXPLODED) return BOMB_EXPLODE_LINGER_TICKS;
        if (reason == RoundEndReason.CT_ELIMINATED || reason == RoundEndReason.T_ELIMINATED) {
            return DEFAULT_LINGER_TICKS + ELIMINATION_EXTRA_TICKS;
        }
        return DEFAULT_LINGER_TICKS;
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
        return reason == RoundEndReason.BOMB_EXPLODED ? T_WIN_AFTER_EXPLODE_TICKS : 1L;
    }
}
