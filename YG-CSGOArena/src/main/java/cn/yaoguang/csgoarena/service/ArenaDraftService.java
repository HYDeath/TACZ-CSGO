package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.BombSite;
import cn.yaoguang.csgoarena.domain.MapTemplate;
import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomDraft;
import cn.yaoguang.csgoarena.storage.FileDraftStore;
import cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns administrator map drafts, exclusive edit locks, and the unified publish
 * pipeline:
 *
 * <pre>RoomDraft -> validate -> immutable MapTemplate -> persist (single tx) -> RoomSession</pre>
 *
 * Publishing rejects invalid drafts with the full error list; a failed publish
 * persists nothing and never opens a half-configured room. The one-room-per-map
 * lease is enforced by {@link MapLeaseRegistry} at match start.
 */
public final class ArenaDraftService {
    public record Lock(UUID owner, RoomDraft draft, long version) {}
    private final CsgoArenaPlugin plugin;
    private final FileDraftStore store;
    private final Map<String, Lock> locks = new ConcurrentHashMap<>();
    /** Which of their drafts an admin works on: the commands name none. */
    private final Map<UUID, String> open = new ConcurrentHashMap<>();

    public ArenaDraftService(CsgoArenaPlugin plugin) {
        this.plugin = plugin;
        this.store = new FileDraftStore(new File(plugin.getDataFolder(), "map-drafts"));
    }

    public synchronized RoomDraft begin(Player admin, String id, String world) {
        Lock existing = locks.get(id);
        if (existing != null && !existing.owner().equals(admin.getUniqueId()) && plugin.getServer().getPlayer(existing.owner()) != null) return null;
        open.put(admin.getUniqueId(), id);
        if (existing != null && existing.owner().equals(admin.getUniqueId())) return existing.draft();
        RoomDraft published = hydrateFromPublished(id, world);
        RoomDraft file = store.find(id).orElse(null);
        RoomDraft draft = DraftSelection.choose(file, published, id, world);
        if (file != null && draft != file) store.delete(id);
        locks.put(id, new Lock(admin.getUniqueId(), draft, System.nanoTime()));
        persist(draft);
        return draft;
    }

    public RoomDraft draft(String id, UUID owner) {
        Lock lock = locks.get(id);
        return lock != null && lock.owner().equals(owner) ? lock.draft() : null;
    }

    /** The draft the given admin works on, if any. Others they have begun stay as they are until they are begun again. */
    public RoomDraft draftOf(UUID owner) {
        String id = open.get(owner);
        return id == null ? null : draft(id, owner);
    }

    public String lockedBy(String id) {
        Lock lock = locks.get(id);
        return lock == null ? null : plugin.getServer().getOfflinePlayer(lock.owner()).getName();
    }

    /**
     * Full publish pipeline. Returns an empty list on success, otherwise every
     * validation or persistence error. Nothing is persisted unless the whole
     * draft is valid, and persistence itself is a single transaction.
     */
    public synchronized List<String> commit(Player admin, RoomDraft draft) {
        Lock lock = locks.get(draft.id());
        if (lock == null || !lock.owner().equals(admin.getUniqueId())) {
            return List.of("你没有持有该草稿的编辑锁");
        }
        List<String> errors = new ArrayList<>(draft.validate());
        if (plugin.getServer().getWorld(draft.world()) == null) {
            errors.add("世界未加载: " + draft.world());
        }
        if (!errors.isEmpty()) return List.copyOf(errors);

        MapTemplate template = toTemplate(draft);
        errors.addAll(template.validate());
        if (!errors.isEmpty()) return List.copyOf(errors);

        if (!(plugin.getRoomTemplates() instanceof SqlRoomTemplateRepository sql)) {
            return List.of("地图发布需要 SQL 存储模式（当前为 YAML），请在 config.yml 配置 storage");
        }
        RoomDefinition definition;
        try {
            definition = new RoomDefinition(draft.id(), draft.displayName(), draft.id(),
                    draft.minPlayers(), draft.maxPlayers(),
                    // Rules a draft knows nothing about stay as they were set for this map.
                    MatchRules.competitive(13).withRoom(sql.find(draft.id()).map(old -> old.rules().room())
                                    .orElse(cn.yaoguang.csgoarena.domain.RoomRules.CS2)).withTarget(draft.targetWins())
                            .withTimings(draft.freezeSeconds() * 20, draft.roundSeconds() * 20, draft.bombSeconds() * 20),
                    RoomDefinition.GameMode.DEFUSAL, true, true, 0L, true,
                    bounds(draft), draft.tBuyzoneSpec(), draft.ctBuyzoneSpec());
        } catch (IllegalArgumentException invalid) {
            return List.of("规则参数无效: " + invalid.getMessage());
        }
        try {
            sql.publish(definition, pointsOf(draft, radius(sql, draft, "A", draft.siteA()), radius(sql, draft, "B", draft.siteB())));
        } catch (RuntimeException failure) {
            plugin.getLogger().severe("Draft publish failed for " + draft.id() + ": " + failure.getMessage());
            return List.of("发布失败：持久化错误，本次未写入任何数据");
        }
        locks.remove(draft.id());
        store.delete(draft.id());
        // Before it was published anybody could build there, also on a map of this name that was deleted before
        if (plugin.getMapEdit() != null) plugin.getMapEdit().changed(draft.id());
        plugin.reloadConfiguredRooms();
        plugin.refreshLobbyRoomsFromPublished(draft.id());
        plugin.getLogger().info("Published map " + draft.id() + " points=" + pointsOf(draft).size()
                + " fingerprint=" + draft.geometryFingerprint());
        return List.of();
    }

    public void persist(RoomDraft draft) {
        if (draft != null) store.save(draft);
    }

    public List<RoomDraft> listDrafts() {
        return store.list();
    }

    private RoomDraft hydrateFromPublished(String id, String fallbackWorld) {
        var repo = plugin.getRoomTemplates();
        if (repo == null) return null;
        var definition = repo.find(id).orElse(null);
        if (definition == null) return null;
        List<SqlRoomTemplateRepository.PointRecord> points = List.of();
        if (repo instanceof SqlRoomTemplateRepository sql) {
            points = sql.findPoints(id, "");
        }
        return hydrate(definition, points, fallbackWorld);
    }

    static RoomDraft hydrate(cn.yaoguang.csgoarena.domain.RoomDefinition definition,
                             List<SqlRoomTemplateRepository.PointRecord> points,
                             String fallbackWorld) {
        String world = fallbackWorld == null || fallbackWorld.isBlank() ? "world" : fallbackWorld;
        RoomDraft draft = new RoomDraft(definition.id(), world);
        draft.displayName(definition.displayName());
        draft.limits(definition.minPlayers(), definition.maxPlayers());
        draft.targetWins(definition.roundsToWin());
        draft.timings(Math.max(1, definition.rules().freezeTicks() / 20),
                Math.max(20, definition.rules().roundTicks() / 20),
                Math.max(5, definition.rules().bombTicks() / 20));
        applyBounds(draft, definition.boundsSpec());
        applyZone(draft, true, definition.tBuyzoneSpec());
        applyZone(draft, false, definition.ctBuyzoneSpec());
        for (SqlRoomTemplateRepository.PointRecord point : points) {
            RoomDraft.Point p = new RoomDraft.Point(point.world(), point.x(), point.y(), point.z(),
                    point.yaw(), point.pitch());
            if (draft.world().isBlank() && point.world() != null) draft.world(point.world());
            String name = point.point().toUpperCase(Locale.ROOT);
            if (name.startsWith("T_SPAWN")) draft.addTSpawn(p);
            else if (name.startsWith("CT_SPAWN")) draft.addCtSpawn(p);
            else draft.applyPoint(name, p);
        }
        draft.basedOnFingerprint(draft.geometryFingerprint());
        draft.markReplaceSpawnsOnNextCapture();
        return draft;
    }

    private static void applyBounds(RoomDraft draft, String spec) {
        String[] parts = spec == null ? new String[0] : spec.split(":", -1);
        if (parts.length < 7) return;
        try {
            String world = parts[0];
            draft.bounds(
                    new RoomDraft.Point(world, Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                            Double.parseDouble(parts[3]), 0f, 0f),
                    new RoomDraft.Point(world, Double.parseDouble(parts[4]), Double.parseDouble(parts[5]),
                            Double.parseDouble(parts[6]), 0f, 0f));
        } catch (NumberFormatException ignored) {
        }
    }

    private static void applyZone(RoomDraft draft, boolean terrorist, String spec) {
        String[] parts = spec == null ? new String[0] : spec.split(":", -1);
        if (parts.length < 5) return;
        try {
            RoomDraft.Zone zone = new RoomDraft.Zone(new RoomDraft.Point(parts[0],
                    Double.parseDouble(parts[1]), Double.parseDouble(parts[2]), Double.parseDouble(parts[3]),
                    0f, 0f), Double.parseDouble(parts[4]));
            if (terrorist) draft.buyzones(zone, draft.ctBuyzone());
            else draft.buyzones(draft.tBuyzone(), zone);
        } catch (NumberFormatException ignored) {
        }
    }

    /** Builds the immutable template used for structural validation. */
    static MapTemplate toTemplate(RoomDraft draft) {
        double r = RoomDraft.SITE_RADIUS;
        MapTemplate.Region playable = new MapTemplate.Region(
                point(draft.boundsMin()), point(draft.boundsMax()));
        return new MapTemplate(draft.id(), draft.world(),
                draft.lobby() == null ? null : point(draft.lobby()),
                point(draft.tSpawns().get(0)), point(draft.ctSpawns().get(0)),
                Map.of(BombSite.A, siteRegion(draft.siteA(), r, playable),
                        BombSite.B, siteRegion(draft.siteB(), r, playable)),
                playable);
    }

    private static MapTemplate.Point point(RoomDraft.Point p) {
        return new MapTemplate.Point(p.x(), p.y(), p.z());
    }

    /** Site trigger cube, intersected with the playable area so validation is exact. */
    private static MapTemplate.Region siteRegion(RoomDraft.Point center, double radius,
                                                 MapTemplate.Region playable) {
        double minX = Math.max(center.x() - radius, playable.min().x());
        double minY = Math.max(center.y() - radius, playable.min().y());
        double minZ = Math.max(center.z() - radius, playable.min().z());
        double maxX = Math.min(center.x() + radius, playable.max().x());
        double maxY = Math.min(center.y() + radius, playable.max().y());
        double maxZ = Math.min(center.z() + radius, playable.max().z());
        return new MapTemplate.Region(new MapTemplate.Point(minX, minY, minZ),
                new MapTemplate.Point(maxX, maxY, maxZ));
    }

    /** A site that stays where it was keeps its size, which a draft knows nothing about. */
    private static double radius(SqlRoomTemplateRepository published, RoomDraft draft, String site, RoomDraft.Point at) {
        return radius(published.findPoint(draft.id(), site).orElse(null), at);
    }

    static double radius(SqlRoomTemplateRepository.PointRecord before, RoomDraft.Point at) {
        boolean same = before != null && Math.abs(before.x() - at.x()) + Math.abs(before.y() - at.y()) + Math.abs(before.z() - at.z()) < 0.01;
        return same ? Math.max(RoomDraft.SITE_RADIUS, before.radius()) : RoomDraft.SITE_RADIUS;
    }

    static List<SqlRoomTemplateRepository.PointRecord> pointsOf(RoomDraft draft) {
        return pointsOf(draft, RoomDraft.SITE_RADIUS, RoomDraft.SITE_RADIUS);
    }

    /** Every point of the draft, persisted together in the publish transaction. */
    private static List<SqlRoomTemplateRepository.PointRecord> pointsOf(RoomDraft draft, double radiusA, double radiusB) {
        List<SqlRoomTemplateRepository.PointRecord> points = new ArrayList<>();
        String id = draft.id();
        if (draft.lobby() != null) points.add(record(id, "LOBBY", draft.lobby(), 0));
        if (draft.spectator() != null) points.add(record(id, "SPECTATOR", draft.spectator(), 0));
        points.add(record(id, "A", draft.siteA(), radiusA));
        points.add(record(id, "B", draft.siteB(), radiusB));
        points.add(record(id, "BOMB_RESET", draft.bombReset(), 0));
        List<RoomDraft.Point> t = draft.tSpawns();
        for (int i = 0; i < t.size(); i++) points.add(record(id, "T_SPAWN_" + (i + 1), t.get(i), 0));
        List<RoomDraft.Point> ct = draft.ctSpawns();
        for (int i = 0; i < ct.size(); i++) points.add(record(id, "CT_SPAWN_" + (i + 1), ct.get(i), 0));
        return points;
    }

    private static SqlRoomTemplateRepository.PointRecord record(String arenaId, String name,
                                                                RoomDraft.Point p, double radius) {
        return new SqlRoomTemplateRepository.PointRecord(arenaId, name, p.world(),
                p.x(), p.y(), p.z(), p.yaw(), p.pitch(), radius);
    }

    private static String bounds(RoomDraft d) {
        RoomDraft.Point a = d.boundsMin(), b = d.boundsMax();
        return a.world() + ":" + a.x() + ":" + a.y() + ":" + a.z() + ":" + b.x() + ":" + b.y() + ":" + b.z();
    }

    public synchronized void delete(String id) {
        if (id == null || id.isBlank()) return;
        locks.remove(id);
        store.delete(id);
    }

    public String snapshotChecklist(UUID owner) {
        RoomDraft draft = draftOf(owner);
        return draft == null ? "" : draft.id() + " | " + draft.checklist()
                + " | 冻结" + draft.freezeSeconds() + "s 回合" + draft.roundSeconds() + "s C4" + draft.bombSeconds() + "s";
    }

    /** Drops the draft the admin works on, with its file. */
    public synchronized void discard(UUID owner) {
        RoomDraft draft = draftOf(owner);
        open.remove(owner);
        if (draft != null) delete(draft.id());
    }
}
