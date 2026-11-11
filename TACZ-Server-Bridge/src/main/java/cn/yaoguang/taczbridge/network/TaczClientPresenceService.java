package cn.yaoguang.taczbridge.network;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers which players completed a TACZ C2S handshake this session.
 *
 * <p>Arena reads this through {@code TaczClientPort}; this class stays free of
 * Arena types so Bridge can load when YG-CSGOArena is absent.
 */
public final class TaczClientPresenceService {
    private final Set<UUID> confirmed = ConcurrentHashMap.newKeySet();

    public void markConfirmed(UUID playerId) {
        if (playerId != null) confirmed.add(playerId);
    }

    public void forget(UUID playerId) {
        if (playerId != null) confirmed.remove(playerId);
    }

    public boolean hasConfirmedHandshake(UUID playerId) {
        return playerId != null && confirmed.contains(playerId);
    }
}
