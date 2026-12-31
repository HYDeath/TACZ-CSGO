package cn.yaoguang.taczbridge.crafting;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The table each player has open. A session has no end of its own: place, distance and table are checked again for
 * every craft. It is closed when the player leaves, dies or changes the world, and when the table is gone.
 */
public final class WorkbenchSessionStore {
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicInteger nextSessionId = new AtomicInteger(1);

    public Session open(Player player, String blockId, Block block, UUID displayId) {
        Session session = new Session(
                player.getUniqueId(), nextId(), blockId, block.getWorld().getUID(),
                block.getX(), block.getY(), block.getZ(), displayId);
        sessions.put(player.getUniqueId(), session);
        return session;
    }

    public Session get(Player player, int sessionId) {
        Session session = sessions.get(player.getUniqueId());
        return session == null || session.sessionId() != sessionId ? null : session;
    }

    /** Whether he has any table open. A request for another one than this comes from a screen he has left. */
    public boolean hasOpen(Player player) {
        return sessions.containsKey(player.getUniqueId());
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
                          UUID worldId, int x, int y, int z, UUID displayId) {
        public Location center(Player player) {
            return new Location(player.getWorld(), x + 0.5, y + 0.5, z + 0.5);
        }
    }
}
