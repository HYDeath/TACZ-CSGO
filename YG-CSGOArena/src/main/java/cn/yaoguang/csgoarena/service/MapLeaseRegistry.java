package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.ArenaLease;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Coordinates the one-active-room lease for each map template. */
public final class MapLeaseRegistry {
    private final Map<String, ArenaLease> leases = new ConcurrentHashMap<>();

    public Optional<ArenaLease> acquire(String mapId, UUID roomId) {
        if (mapId == null || mapId.isBlank() || roomId == null) return Optional.empty();
        ArenaLease candidate = new ArenaLease(mapId, roomId, Instant.now());
        ArenaLease existing = leases.putIfAbsent(mapId, candidate);
        return existing == null || existing.roomId().equals(roomId)
                ? Optional.of(candidate) : Optional.empty();
    }

    public boolean release(String mapId, UUID roomId) {
        if (mapId == null || roomId == null) return false;
        ArenaLease current = leases.get(mapId);
        return current != null && current.roomId().equals(roomId) && leases.remove(mapId, current);
    }

    public boolean release(UUID roomId) {
        boolean released = false;
        for (var entry : leases.entrySet()) {
            if (entry.getValue().roomId().equals(roomId)) {
                released |= leases.remove(entry.getKey(), entry.getValue());
            }
        }
        return released;
    }

    public Optional<ArenaLease> lease(String mapId) {
        return Optional.ofNullable(leases.get(mapId));
    }

    public Map<String, ArenaLease> snapshot() {
        return Map.copyOf(leases);
    }
}
