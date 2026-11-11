package cn.yaoguang.csgoarena.domain;

import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class RoomInstance {
    private final UUID id;
    private final RoomDefinition definition;
    private final ArenaLease lease;
    private final RoomStateMachine states = new RoomStateMachine();
    private final Map<UUID, Team> teams = new ConcurrentHashMap<>();

    public RoomInstance(UUID id, RoomDefinition definition, ArenaLease lease) {
        this.id = Objects.requireNonNull(id, "id");
        this.definition = Objects.requireNonNull(definition, "definition");
        this.lease = Objects.requireNonNull(lease, "lease");
        if (!id.equals(lease.roomId()) || !definition.mapTemplateId().equals(lease.mapId())) {
            throw new IllegalArgumentException("lease does not belong to room definition");
        }
    }

    public UUID id() { return id; }
    public RoomDefinition definition() { return definition; }
    public ArenaLease lease() { return lease; }
    public RoomState state() { return states.state(); }
    public Map<UUID, Team> teams() { return Collections.unmodifiableMap(teams); }

    public synchronized void join(UUID playerId, Team team) {
        if (state() != RoomState.LOBBY || team == Team.SPECTATOR) throw new IllegalStateException("join requires lobby and playing team");
        long players = teams.values().stream().filter(value -> value != Team.SPECTATOR).count();
        Team previous = teams.get(playerId);
        if (previous == null || previous == Team.SPECTATOR) {
            if (players >= definition.maxPlayers()) throw new IllegalStateException("room is full");
        }
        teams.put(playerId, team);
    }

    public synchronized void spectate(UUID playerId) { teams.put(playerId, Team.SPECTATOR); }
    public synchronized void leave(UUID playerId) { teams.remove(playerId); }
    public synchronized void transitionTo(RoomState next) {
        if (next == RoomState.LIVE) {
            long players = teams.values().stream().filter(value -> value != Team.SPECTATOR).count();
            if (players < definition.minPlayers()) throw new IllegalStateException("not enough players to start");
        }
        states.transitionTo(next);
    }
}
