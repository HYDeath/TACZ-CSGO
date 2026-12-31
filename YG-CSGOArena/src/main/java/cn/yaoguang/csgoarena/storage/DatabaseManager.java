package cn.yaoguang.csgoarena.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;
import java.io.File;
import java.sql.*;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns the connection pool, schema migrations, and storage executor. */
public final class DatabaseManager implements AutoCloseable {
    static final int SCHEMA_VERSION = 4;
    private final HikariDataSource dataSource;
    private final ExecutorService executor;
    private final StorageConfig.Type type;
    private final AtomicBoolean closing = new AtomicBoolean();

    public DatabaseManager(StorageConfig config, File dataFolder) {
        Objects.requireNonNull(config, "config");
        this.type = config.type();
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName("YG-CSGOArena-storage");
        hikari.setJdbcUrl(jdbcUrl(config, dataFolder));
        hikari.setUsername(config.user());
        hikari.setPassword(config.password());
        hikari.setMaximumPoolSize(config.type() == StorageConfig.Type.SQLITE ? 1 : config.poolSize());
        hikari.setMinimumIdle(1);
        hikari.setConnectionTimeout(10_000);
        hikari.setValidationTimeout(3_000);
        hikari.setIdleTimeout(300_000);
        hikari.setMaxLifetime(1_800_000);
        if (config.type() == StorageConfig.Type.SQLITE) {
            hikari.setConnectionInitSql("PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000; PRAGMA journal_mode=WAL");
        } else {
            hikari.addDataSourceProperty("connectTimeout", "10000");
            hikari.addDataSourceProperty("socketTimeout", "30000");
            hikari.addDataSourceProperty("tcpKeepAlive", "true");
        }
        dataSource = new HikariDataSource(hikari);
        executor = Executors.newFixedThreadPool(config.type() == StorageConfig.Type.SQLITE ? 1 : config.poolSize(),
                Thread.ofPlatform().name("csgo-storage-", 0).daemon(true).factory());
        migrate();
    }

    public DataSource dataSource() { return dataSource; }

    public CompletableFuture<Void> execute(Runnable operation) {
        if (closing.get()) return CompletableFuture.failedFuture(new RejectedExecutionException("storage is closing"));
        return CompletableFuture.runAsync(operation, executor);
    }

    public boolean isClosing() { return closing.get(); }

    private void migrate() {
        try (Connection connection = dataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (Statement st = connection.createStatement()) {
                    st.executeUpdate("create table if not exists schema_version (version int not null)");
                }
                int current = currentVersion(connection);
                if (current > SCHEMA_VERSION) throw new SQLException("database schema " + current + " is newer than supported " + SCHEMA_VERSION);
                if (current < 1) migrateV1(connection);
                if (current < 2) migrateV2(connection);
                if (current < 3) migrateV3(connection);
                if (current < 4) migrateV4(connection);
                connection.commit();
            } catch (SQLException failure) {
                connection.rollback();
                throw failure;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        } catch (SQLException e) {
            close();
            throw new IllegalStateException("failed to migrate CSGO storage", e);
        }
    }

    private static int currentVersion(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("select max(version) from schema_version")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static void migrateV1(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.executeUpdate("create table if not exists room_templates (id varchar(64) primary key,display_name varchar(128) not null,map_template_id varchar(128) not null,min_players int not null,max_players int not null,target_wins int not null,mode varchar(32) not null,allow_mid_join boolean not null,allow_spectate boolean not null,stake_amount bigint not null,bounds_spec text not null,t_buyzone_spec text not null,ct_buyzone_spec text not null)");
            st.executeUpdate("create table if not exists arena_points (arena_id varchar(64) not null,point varchar(32) not null,world varchar(128) not null,x double not null,y double not null,z double not null,yaw float not null,pitch float not null,radius double not null,primary key(arena_id, point))");
            st.executeUpdate("insert into schema_version(version) values(1)");
        }
    }

    private static void migrateV2(Connection c) throws SQLException {
        addColumn(c, "room_templates", "display_name", "varchar(128) not null default ''");
        addColumn(c, "room_templates", "bounds_spec", "text not null default ''");
        addColumn(c, "room_templates", "t_buyzone_spec", "text not null default ''");
        addColumn(c, "room_templates", "ct_buyzone_spec", "text not null default ''");
        try (Statement st = c.createStatement()) { st.executeUpdate("insert into schema_version(version) values(2)"); }
    }

    private static void migrateV3(Connection c) throws SQLException {
        // Explicit migration semantics: 0 means "legacy row" and keeps the
        // pre-migration mode defaults, so old maps never silently change.
        addColumn(c, "room_templates", "freeze_ticks", "int not null default 0");
        addColumn(c, "room_templates", "round_ticks", "int not null default 0");
        addColumn(c, "room_templates", "bomb_ticks", "int not null default 0");
        try (Statement st = c.createStatement()) { st.executeUpdate("insert into schema_version(version) values(3)"); }
    }

    /** Servers in use are at version 3 already, so a new column always needs a version of its own. */
    private static void migrateV4(Connection c) throws SQLException {
        addColumn(c, "room_templates", "custom_rules", "text");
        try (Statement st = c.createStatement()) { st.executeUpdate("insert into schema_version(version) values(4)"); }
    }

    private static void addColumn(Connection c, String table, String column, String definition) throws SQLException {
        if (columnExists(c.getMetaData(), table, column)) return;
        try (Statement st = c.createStatement()) {
            st.executeUpdate("alter table " + table + " add column " + column + " " + definition);
        }
    }

    static boolean columnExists(DatabaseMetaData metadata, String table, String column) throws SQLException {
        // Only this database: another one on the same MySQL server may have the column already.
        String database = metadata.getConnection().getCatalog();
        for (String candidate : new String[]{table, table.toUpperCase(Locale.ROOT), table.toLowerCase(Locale.ROOT)}) {
            try (ResultSet rs = metadata.getColumns(database, null, candidate, null)) {
                while (rs.next()) if (column.equalsIgnoreCase(rs.getString("COLUMN_NAME"))) return true;
            }
        }
        return false;
    }

    private static String jdbcUrl(StorageConfig config, File dataFolder) {
        if (config.type() == StorageConfig.Type.MYSQL) {
            return "jdbc:mysql://" + config.host() + ':' + config.port() + '/' + config.database()
                    + "?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=UTC";
        }
        File folder = Objects.requireNonNull(dataFolder, "dataFolder");
        if (!folder.exists() && !folder.mkdirs()) throw new IllegalStateException("failed to create data folder " + folder);
        return "jdbc:sqlite:" + new File(folder, config.sqliteFile()).getAbsolutePath();
    }

    @Override public void close() {
        if (!closing.compareAndSet(false, true)) return;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) executor.shutdownNow();
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        } finally {
            dataSource.close();
        }
    }
}
