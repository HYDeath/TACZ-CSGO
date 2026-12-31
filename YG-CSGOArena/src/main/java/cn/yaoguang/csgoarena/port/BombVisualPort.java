package cn.yaoguang.csgoarena.port;

import java.util.UUID;

/**
 * Bridge-implemented teardown channel for C4 visuals. Arena (the single bomb
 * authority) calls this at round end, match end, room close and plugin
 * disable, so Bridge-side fuse timers, bossbars and client display entities
 * can never outlive the round that owns them (no ghost bombs).
 */
public interface BombVisualPort {
    /** Idempotent: clearing an already-removed bomb must be a no-op. */
    void clearBomb(UUID roomId, String roundId, String reason);

    /**
     * T-only carry/drop locator. {@code state} 5 = carried, 6 = dropped, 4 = clear.
     * CT recipients must not be included in {@code terroristIds}.
     */
    default void publishCarryState(UUID roomId, String roundId, int state, UUID carrierId,
                                   String world, double x, double y, double z, long revision,
                                   java.util.Collection<UUID> terroristIds) {}

    default void publishCorpse(UUID roomId, String roundId, UUID victimId,
                               String world, double x, double y, double z, float yaw,
                               java.util.Collection<UUID> recipients) {}

    /** New round or end of the match: no smoke and no grenade of the last round is left. */
    default void clearGrenades(java.util.function.Predicate<org.bukkit.Location> inside,
                               java.util.Collection<UUID> players) {}

    default void clearCorpses(UUID roomId, String roundId,
                              java.util.Collection<UUID> recipients) {}
}
