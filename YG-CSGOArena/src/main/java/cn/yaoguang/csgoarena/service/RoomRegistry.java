package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomState;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Thread-safe registry of all active {@link RoomSession}s.
 *
 * <p>Reads are lock-free (ConcurrentHashMap). Writes (create, close)
 * are rare and also lock-free. The registry itself never drives state
 * transitions; that job belongs to {@link MatchCoordinator}.
 */
public final class RoomRegistry {

    private final ConcurrentHashMap<UUID, RoomSession> sessions = new ConcurrentHashMap<>();

    /** Create and register a new room in LOBBY state. */
    public RoomSession create(UUID roomId, RoomDefinition definition) {
        return create(roomId, definition, null);
    }

    public RoomSession create(UUID roomId, RoomDefinition definition, UUID ownerId) {
        Objects.requireNonNull(roomId,    "roomId");
        Objects.requireNonNull(definition, "definition");
        if (sessions.containsKey(roomId)) {
            throw new IllegalStateException("room already exists: " + roomId);
        }
        var session = new RoomSession(roomId, definition, ownerId);
        sessions.put(roomId, session);
        return session;
    }

    /**
     * Remove a room from the registry.
     *
     * <p>The caller is responsible for ensuring the room's match has already
     * ended and inventories have been restored before calling this.
     */
    public void close(UUID roomId) {
        sessions.remove(roomId);
    }

    /** Returns the room session, or empty if not found. */
    public Optional<RoomSession> find(UUID roomId) {
        return Optional.ofNullable(sessions.get(roomId));
    }

    /**
     * Returns the room the given player is currently in, or empty.
     *
     * <p>Scans all rooms; call only when needed (join, quit, reconnect).
     */
    public Optional<RoomSession> findByPlayer(UUID playerId) {
        return sessions.values().stream()
                .filter(s -> s.contains(playerId))
                .findFirst();
    }

    /** Returns all rooms in the given state. */
    public List<RoomSession> roomsInState(RoomState state) {
        return sessions.values().stream()
                .filter(s -> s.state() == state)
                .collect(Collectors.toList());
    }

    /** Returns all rooms currently active (LOBBY through ROUND_END). */
    public Collection<RoomSession> allRooms() {
        return Collections.unmodifiableCollection(sessions.values());
    }

    public int size() { return sessions.size(); }
}
