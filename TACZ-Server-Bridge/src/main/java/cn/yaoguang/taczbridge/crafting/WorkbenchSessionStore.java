package cn.yaoguang.taczbridge.crafting;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Tracks short-lived authoritative workbench sessions for each player. */
public final class WorkbenchSessionStore {
    private static final long SESSION_TTL_NANOS = Duration.ofMinutes(5).toNanos();

    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicInteger nextSessionId = new AtomicInteger(1);

    public Session open(Player player, String blockId, Block block, UUID displayId) {
        Session session = new Session(
                player.getUniqueId(), nextId(), blockId, block.getWorld().getUID(),
                block.getX(), block.getY(), block.getZ(), displayId,
                System.nanoTime() + SESSION_TTL_NANOS);
        sessions.put(player.getUniqueId(), session);
        return session;
    }

    public Session get(Player player, int sessionId) {
        Session session = sessions.get(player.getUniqueId());
        if (session == null || session.sessionId() != sessionId) return null;
        if (System.nanoTime() > session.expiresAtNanos()) {
            sessions.remove(player.getUniqueId(), session);
            return null;
        }
        return session;
    }

    public void refresh(Session session) {
        sessions.computeIfPresent(session.playerId(), (playerId, current) ->
                current.sessionId() == session.sessionId()
                        ? current.withExpiry(System.nanoTime() + SESSION_TTL_NANOS)
                        : current);
    }

    public void close(UUID playerId) {
        sessions.remove(playerId);
    }

    public void closeAt(Block block, UUID displayId) {
        UUID worldId = block.getWorld().getUID();
        sessions.entrySet().removeIf(entry -> {
            Session session = entry.getValue();
            return session.worldId().equals(worldId)
                    && session.x() == block.getX()
                    && session.y() == block.getY()
                    && session.z() == block.getZ()
                    && session.displayId().equals(displayId);
        });
    }

    public void clear() {
        sessions.clear();
    }

    private int nextId() {
        return nextSessionId.getAndUpdate(id -> id == Integer.MAX_VALUE ? 1 : id + 1);
    }

    public record Session(UUID playerId, int sessionId, String blockId,
                          UUID worldId, int x, int y, int z, UUID displayId,
                          long expiresAtNanos) {
        public Location center(Player player) {
            return new Location(player.getWorld(), x + 0.5, y + 0.5, z + 0.5);
        }

        private Session withExpiry(long newExpiry) {
            return new Session(playerId, sessionId, blockId, worldId,
                    x, y, z, displayId, newExpiry);
        }
    }
}
