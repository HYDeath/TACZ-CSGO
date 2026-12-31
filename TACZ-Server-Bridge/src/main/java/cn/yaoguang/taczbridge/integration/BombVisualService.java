package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.port.BombVisualPort;
import cn.yaoguang.taczbridge.TaczBridgePlugin;

import java.util.UUID;

/**
 * Arena calls this at round/match/room boundaries so Bridge-side C4 fuse
 * timers, bossbars and client display entities are torn down with the round
 * that owns them. Delegates to the shoot handler's idempotent cancel.
 */
public final class BombVisualService implements BombVisualPort {
    private final TaczBridgePlugin plugin;

    public BombVisualService(TaczBridgePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void clearBomb(UUID roomId, String roundId, String reason) {
        var handler = plugin.getShootHandler();
        if (handler != null) handler.cancelBomb(roomId, roundId, reason);
    }

    @Override
    public void publishCarryState(UUID roomId, String roundId, int state, UUID carrierId,
                                  String world, double x, double y, double z, long revision,
                                  java.util.Collection<UUID> terroristIds) {
        var handler = plugin.getShootHandler();
        if (handler != null) {
            handler.broadcastCarryBombState(roomId, roundId, state, carrierId, x, y, z, revision, terroristIds);
        }
    }

    @Override
    public void publishCorpse(UUID roomId, String roundId, UUID victimId,
                              String world, double x, double y, double z, float yaw,
                              java.util.Collection<UUID> recipients) {
        var handler = plugin.getShootHandler();
        if (handler != null) {
            handler.broadcastCorpse(roomId, roundId, 1, victimId, x, y, z, yaw, recipients);
        }
    }

    @Override
    public void clearGrenades(java.util.function.Predicate<org.bukkit.Location> inside,
                              java.util.Collection<UUID> players) {
        var handler = plugin.getShootHandler();
        if (handler != null) handler.clearGrenades(inside, players);
    }

    @Override
    public void clearCorpses(UUID roomId, String roundId, java.util.Collection<UUID> recipients) {
        var handler = plugin.getShootHandler();
        if (handler != null) {
            handler.broadcastCorpse(roomId, roundId, 2, new UUID(0, 0), 0, 0, 0, 0, recipients);
        }
    }
}
