package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.RoomDefinition;

import javax.sql.DataSource;
import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** SQL-backed repository. Every operation borrows and closes its own pooled connection. */
public final class SqlRoomTemplateRepository implements RoomTemplateRepository, AutoCloseable {
    public record PointRecord(String arenaId, String point, String world,
                              double x, double y, double z, float yaw, float pitch, double radius) {}

    private final DatabaseManager database;
    private final DataSource dataSource;
    private final StorageConfig.Type type;
    private final ConcurrentHashMap<String, List<PointRecord>> pointCache = new ConcurrentHashMap<>();

    public SqlRoomTemplateRepository(StorageConfig config, File dataFolder) {
        this(new DatabaseManager(config, dataFolder), config.type());
    }

    public SqlRoomTemplateRepository(DatabaseManager database, StorageConfig.Type type) {
        this.database = Objects.requireNonNull(database);
        this.dataSource = database.dataSource();
        this.type = Objects.requireNonNull(type);
        refreshPointCache();
    }

    @Override public List<RoomDefinition> loadAll() {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("select * from room_templates order by id");
             ResultSet rs = ps.executeQuery()) {
            List<RoomDefinition> result = new ArrayList<>();
            while (rs.next()) result.add(read(rs));
            return List.copyOf(result);
        } catch (SQLException e) { throw failure("load room templates", e); }
    }

    @Override public Optional<RoomDefinition> find(String id) {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("select * from room_templates where lower(id)=lower(?)")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? Optional.of(read(rs)) : Optional.empty(); }
        } catch (SQLException e) { throw failure("find room template", e); }
    }

    @Override public void save(RoomDefinition definition) {
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(saveSql())) {
            write(ps, definition);
            ps.executeUpdate();
        } catch (SQLException e) { throw failure("save room template", e); }
    }

    private String saveSql() {
        return type == StorageConfig.Type.SQLITE
                ? "insert into room_templates(id,display_name,map_template_id,min_players,max_players,target_wins,mode,allow_mid_join,allow_spectate,stake_amount,bounds_spec,t_buyzone_spec,ct_buyzone_spec,freeze_ticks,round_ticks,bomb_ticks) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) on conflict(id) do update set display_name=excluded.display_name,map_template_id=excluded.map_template_id,min_players=excluded.min_players,max_players=excluded.max_players,target_wins=excluded.target_wins,mode=excluded.mode,allow_mid_join=excluded.allow_mid_join,allow_spectate=excluded.allow_spectate,stake_amount=excluded.stake_amount,bounds_spec=excluded.bounds_spec,t_buyzone_spec=excluded.t_buyzone_spec,ct_buyzone_spec=excluded.ct_buyzone_spec,freeze_ticks=excluded.freeze_ticks,round_ticks=excluded.round_ticks,bomb_ticks=excluded.bomb_ticks"
                : "insert into room_templates(id,display_name,map_template_id,min_players,max_players,target_wins,mode,allow_mid_join,allow_spectate,stake_amount,bounds_spec,t_buyzone_spec,ct_buyzone_spec,freeze_ticks,round_ticks,bomb_ticks) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) as new on duplicate key update display_name=new.display_name,map_template_id=new.map_template_id,min_players=new.min_players,max_players=new.max_players,target_wins=new.target_wins,mode=new.mode,allow_mid_join=new.allow_mid_join,allow_spectate=new.allow_spectate,stake_amount=new.stake_amount,bounds_spec=new.bounds_spec,t_buyzone_spec=new.t_buyzone_spec,ct_buyzone_spec=new.ct_buyzone_spec,freeze_ticks=new.freeze_ticks,round_ticks=new.round_ticks,bomb_ticks=new.bomb_ticks";
    }

    private String insertPointSql() {
        return type == StorageConfig.Type.SQLITE
                ? "insert into arena_points(arena_id,point,world,x,y,z,yaw,pitch,radius) values(?,?,?,?,?,?,?,?,?) on conflict(arena_id,point) do update set world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch,radius=excluded.radius"
                : "insert into arena_points(arena_id,point,world,x,y,z,yaw,pitch,radius) values(?,?,?,?,?,?,?,?,?) as new on duplicate key update world=new.world,x=new.x,y=new.y,z=new.z,yaw=new.yaw,pitch=new.pitch,radius=new.radius";
    }

    /**
     * Atomic publish for the draft pipeline: the definition and the complete
     * point set are written in a single transaction. Failure rolls everything
     * back, so a failed publish never leaves a half-configured map behind.
     */
    public void publish(RoomDefinition definition, List<PointRecord> points) {
        for (PointRecord p : points) {
            if (!p.arenaId().equalsIgnoreCase(definition.mapTemplateId())) {
                throw new IllegalArgumentException("point " + p.point() + " belongs to '" + p.arenaId()
                        + "' but the definition's map template is '" + definition.mapTemplateId() + "'");
            }
        }
        try (Connection c = dataSource.getConnection()) {
            boolean autoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(saveSql())) {
                    write(ps, definition);
                    ps.executeUpdate();
                }
                try (PreparedStatement del = c.prepareStatement("delete from arena_points where lower(arena_id)=lower(?)")) {
                    del.setString(1, definition.mapTemplateId());
                    del.executeUpdate();
                }
                try (PreparedStatement ins = c.prepareStatement(insertPointSql())) {
                    for (PointRecord p : points) {
                        ins.setString(1, p.arenaId()); ins.setString(2, p.point()); ins.setString(3, p.world());
                        ins.setDouble(4, p.x()); ins.setDouble(5, p.y()); ins.setDouble(6, p.z());
                        ins.setFloat(7, p.yaw()); ins.setFloat(8, p.pitch()); ins.setDouble(9, p.radius());
                        ins.addBatch();
                    }
                    ins.executeBatch();
                }
                c.commit();
                refreshArenaPoints(c, definition.mapTemplateId());
            } catch (SQLException | RuntimeException failure) {
                c.rollback();
                throw failure;
            } finally {
                c.setAutoCommit(autoCommit);
            }
        } catch (SQLException e) { throw failure("publish room template", e); }
    }

    @Override public void delete(String id) {
        try (Connection c = dataSource.getConnection()) {
            boolean autoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement points = c.prepareStatement("delete from arena_points where lower(arena_id)=lower(?)")) {
                    points.setString(1, id);
                    points.executeUpdate();
                }
                try (PreparedStatement templates = c.prepareStatement("delete from room_templates where lower(id)=lower(?)")) {
                    templates.setString(1, id);
                    templates.executeUpdate();
                }
                c.commit();
                pointCache.remove(key(id));
            } catch (SQLException failure) {
                c.rollback();
                throw failure;
            } finally {
                c.setAutoCommit(autoCommit);
            }
        } catch (SQLException e) { throw failure("delete room template", e); }
    }

    public void savePoint(String arenaId, String point, String world,
                          double x, double y, double z, float yaw, float pitch, double radius) {
        String sql = type == StorageConfig.Type.SQLITE
                ? "insert into arena_points(arena_id,point,world,x,y,z,yaw,pitch,radius) values(?,?,?,?,?,?,?,?,?) on conflict(arena_id,point) do update set world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch,radius=excluded.radius"
                : "insert into arena_points(arena_id,point,world,x,y,z,yaw,pitch,radius) values(?,?,?,?,?,?,?,?,?) as new on duplicate key update world=new.world,x=new.x,y=new.y,z=new.z,yaw=new.yaw,pitch=new.pitch,radius=new.radius";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, arenaId); ps.setString(2, point); ps.setString(3, world);
            ps.setDouble(4, x); ps.setDouble(5, y); ps.setDouble(6, z);
            ps.setFloat(7, yaw); ps.setFloat(8, pitch); ps.setDouble(9, radius);
            ps.executeUpdate();
            refreshArenaPoints(c, arenaId);
        } catch (SQLException e) { throw failure("save arena point", e); }
    }

    /** Cache-only runtime lookup; never performs JDBC on a Folia tick. */
    public Optional<PointRecord> findPoint(String arenaId, String point) {
        return cachedPoints(arenaId).stream().filter(p -> p.point().equalsIgnoreCase(point)).findFirst();
    }

    /** Cache-only runtime lookup; never performs JDBC on a Folia tick. */
    public List<PointRecord> findPoints(String arenaId, String prefix) {
        String normalized = prefix == null ? "" : prefix.toUpperCase(Locale.ROOT);
        return cachedPoints(arenaId).stream()
                .filter(p -> p.point().toUpperCase(Locale.ROOT).startsWith(normalized)).toList();
    }

    public void refreshPointCache() {
        Map<String, List<PointRecord>> loaded = new HashMap<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("select * from arena_points order by arena_id, point");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                PointRecord point = readPoint(rs);
                loaded.computeIfAbsent(key(point.arenaId()), ignored -> new ArrayList<>()).add(point);
            }
        } catch (SQLException e) { throw failure("refresh arena point cache", e); }
        pointCache.clear();
        loaded.forEach((arena, points) -> pointCache.put(arena, List.copyOf(points)));
    }

    private void refreshArenaPoints(Connection c, String arenaId) throws SQLException {
        List<PointRecord> loaded = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("select * from arena_points where lower(arena_id)=lower(?) order by point")) {
            ps.setString(1, arenaId);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) loaded.add(readPoint(rs)); }
        }
        pointCache.put(key(arenaId), List.copyOf(loaded));
    }

    private List<PointRecord> cachedPoints(String arenaId) {
        return pointCache.getOrDefault(key(arenaId), List.of());
    }

    public DatabaseManager database() { return database; }

    @Override public void close() { database.close(); }

    private static PointRecord readPoint(ResultSet rs) throws SQLException {
        return new PointRecord(rs.getString("arena_id"), rs.getString("point"), rs.getString("world"),
                rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("z"),
                rs.getFloat("yaw"), rs.getFloat("pitch"), rs.getDouble("radius"));
    }

    private static RoomDefinition read(ResultSet rs) throws SQLException {
        RoomDefinition base = new RoomDefinition(rs.getString("id"), emptyToId(rs.getString("display_name"), rs.getString("id")),
                rs.getString("map_template_id"), rs.getInt("min_players"), rs.getInt("max_players"),
                rs.getInt("target_wins"), parseMode(rs.getString("mode")), rs.getBoolean("allow_mid_join"),
                rs.getBoolean("allow_spectate"), rs.getLong("stake_amount"), rs.getString("bounds_spec"),
                rs.getString("t_buyzone_spec"), rs.getString("ct_buyzone_spec"));
        int freeze = rs.getInt("freeze_ticks");
        int round = rs.getInt("round_ticks");
        int bomb = rs.getInt("bomb_ticks");
        // 0 marks a legacy row: keep the mode defaults so migration never
        // silently changes how an old map plays.
        if (freeze <= 0 || round <= 0 || bomb <= 0) return base;
        return new RoomDefinition(base.id(), base.displayName(), base.mapTemplateId(),
                base.minPlayers(), base.maxPlayers(), base.rules().withTimings(freeze, round, bomb),
                base.gameMode(), base.allowMidJoin(), base.allowSpectate(), base.stakeAmount(),
                base.officialRewardFallback(), base.boundsSpec(), base.tBuyzoneSpec(), base.ctBuyzoneSpec());
    }

    private static void write(PreparedStatement ps, RoomDefinition d) throws SQLException {
        ps.setString(1, d.id()); ps.setString(2, d.displayName()); ps.setString(3, d.mapTemplateId());
        ps.setInt(4, d.minPlayers()); ps.setInt(5, d.maxPlayers()); ps.setInt(6, d.roundsToWin());
        ps.setString(7, d.gameMode().name()); ps.setBoolean(8, d.allowMidJoin()); ps.setBoolean(9, d.allowSpectate());
        ps.setLong(10, d.stakeAmount()); ps.setString(11, d.boundsSpec());
        ps.setString(12, d.tBuyzoneSpec()); ps.setString(13, d.ctBuyzoneSpec());
        ps.setInt(14, d.rules().freezeTicks()); ps.setInt(15, d.rules().roundTicks());
        ps.setInt(16, d.rules().bombTicks());
    }

    private static String key(String value) { return value.toLowerCase(Locale.ROOT); }
    private static String emptyToId(String value, String id) { return value == null || value.isBlank() ? id : value; }
    private static RoomDefinition.GameMode parseMode(String value) {
        try { return RoomDefinition.GameMode.valueOf(value == null ? "DEFUSAL" : value.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return RoomDefinition.GameMode.DEFUSAL; }
    }
    private static IllegalStateException failure(String operation, SQLException error) {
        return new IllegalStateException("failed to " + operation, error);
    }
}
