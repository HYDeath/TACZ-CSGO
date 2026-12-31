package cn.yaoguang.csgoarena.service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Locks a published map for admin block edits so rooms cannot start on it. */
public final class ArenaMapEditService {
    private final MapLeaseRegistry leases;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public ArenaMapEditService(MapLeaseRegistry leases) {
        this.leases = leases;
    }

    public record Session(String mapId, UUID leaseId) {}

    private final java.util.Map<String, Integer> edited = new java.util.concurrent.ConcurrentHashMap<>();

    public String begin(UUID adminId, String mapId) {
        if (adminId == null || mapId == null || mapId.isBlank()) return "地图ID无效。";
        Session existing = sessions.get(adminId);
        if (existing != null) return "你已在编辑 " + existing.mapId() + "，先 /csgo admin edit confirm。";
        UUID leaseId = UUID.nameUUIDFromBytes(("edit:" + adminId + ":" + mapId).getBytes());
        if (leases.acquire(mapId, leaseId).isEmpty()) {
            return "地图 " + mapId + " 正在被房间占用，无法进入编辑。";
        }
        sessions.put(adminId, new Session(mapId, leaseId));
        return null;
    }

    public String confirm(UUID adminId) {
        return confirm(adminId, null);
    }

    public String confirm(UUID adminId, java.util.function.Consumer<String> mapId) {
        Session session = sessions.remove(adminId);
        if (session == null) return "你没有进行中的地图编辑。";
        leases.release(session.mapId(), session.leaseId());
        changed(session.mapId());
        if (mapId != null) mapId.accept(session.mapId());
        return null;
    }

    /** Its blocks may be others now, so that the picture of the radar has to be read again. */
    public void changed(String mapId) { edited.merge(mapId.toLowerCase(java.util.Locale.ROOT), 1, Integer::sum); }

    /** How often a rebuilding of this map was confirmed or the map was published since the server started, whether a block changed or not. */
    public int edited(String mapId) { return edited.getOrDefault(mapId.toLowerCase(java.util.Locale.ROOT), 0); }

    /** Whether somebody rebuilds this map now. For every thread. */
    public boolean isBeingEdited(String mapId) {
        if (sessions.isEmpty()) return false;
        for (Session session : sessions.values()) if (session.mapId().equalsIgnoreCase(mapId)) return true;
        return false;
    }

    public boolean isEditing(UUID adminId) {
        return adminId != null && sessions.containsKey(adminId);
    }

    public Session session(UUID adminId) {
        return adminId == null ? null : sessions.get(adminId);
    }

    /** For somebody who left and did not come back: rooms can start on the map again. @return the map, or null */
    public String forget(UUID adminId) {
        String[] map = {null};
        confirm(adminId, mapId -> map[0] = mapId);
        return map[0];
    }
}
