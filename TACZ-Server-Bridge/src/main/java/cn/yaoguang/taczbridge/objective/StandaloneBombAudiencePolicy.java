package cn.yaoguang.taczbridge.objective;

import cn.yaoguang.taczbridge.network.TaczMux;

import java.util.Set;

/**
 * Standalone (out-of-arena) C4 must not fan out CSGO bomb packets to the
 * whole server. Unknown or older {@code tacz:s2c_bomb_state_v1} clients
 * disconnect on that payload.
 */
public final class StandaloneBombAudiencePolicy {
    public static final double RANGE_BLOCKS = 96.0;
    public static final double RANGE_BLOCKS_SQUARED = RANGE_BLOCKS * RANGE_BLOCKS;
    public static final int STANDALONE_PROTOCOL = 1;
    public static final int ARENA_PROTOCOL = 3;
    public static final String BOMB_STATE_CHANNEL = "tacz:s2c_bomb_state_v1";

    private StandaloneBombAudiencePolicy() {
    }

    public static boolean include(boolean sameWorld, double distanceSquared,
                                  boolean planter, boolean listensToBombState) {
        if (!sameWorld) {
            return false;
        }
        if (planter) {
            return true;
        }
        if (!listensToBombState) {
            return false;
        }
        return Double.isFinite(distanceSquared) && distanceSquared <= RANGE_BLOCKS_SQUARED;
    }

    public static boolean listensToBombState(Set<String> channels) {
        return channels != null && (channels.contains(BOMB_STATE_CHANNEL) || channels.contains(TaczMux.CHANNEL));
    }

    /** Every C4 is a round of its own: the client takes the second one of a player for old news otherwise. */
    public static String round(java.util.UUID planter, long plantedAtMs) {
        return "standalone-" + planter + "-" + plantedAtMs;
    }

    public static int protocol(boolean arenaAuthoritative) {
        return arenaAuthoritative ? ARENA_PROTOCOL : STANDALONE_PROTOCOL;
    }
}
