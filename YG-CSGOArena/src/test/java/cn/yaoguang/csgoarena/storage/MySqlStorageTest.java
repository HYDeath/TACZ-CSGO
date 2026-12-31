package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.csgoarena.domain.RoomRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Two servers with a database each on the same MySQL. Runs only with {@code CSGO_TEST_MYSQL=port:user:password}
 * of an empty server on this machine that is there for the test alone: the databases are dropped.
 */
@EnabledIfEnvironmentVariable(named = "CSGO_TEST_MYSQL", matches = ".+")
class MySqlStorageTest {
    private static final String LIVE = "csgo_live";
    private static final String TRIAL = "csgo_trial";

    private static StorageConfig config(String database) {
        String[] server = System.getenv("CSGO_TEST_MYSQL").split(":", 3);
        return new StorageConfig(StorageConfig.Type.MYSQL, "", "127.0.0.1", Integer.parseInt(server[0]), database, server[1], server[2], 3);
    }

    private static Connection open(String database) throws SQLException {
        StorageConfig config = config(database);
        return DriverManager.getConnection("jdbc:mysql://127.0.0.1:" + config.port() + "/" + database + "?useSSL=false", config.user(), config.password());
    }

    private static void run(String database, String... lines) throws SQLException {
        try (Connection c = open(database); Statement st = c.createStatement()) {
            for (String line : lines) st.executeUpdate(line);
        }
    }

    private static int number(String database, String query) throws SQLException {
        try (Connection c = open(database); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(query)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private static RoomDefinition map(String id, int players) { return new RoomDefinition(id, id, 2, players, 13); }

    @BeforeEach void empty() throws SQLException {
        run("", "drop database if exists " + LIVE, "drop database if exists " + TRIAL, "create database " + LIVE, "create database " + TRIAL);
    }

    @Test void aNewDatabaseTakesMapsAndPointsAndKeepsThem() throws SQLException {
        RoomDefinition own = map("dust2", 10).withRules(map("dust2", 10).rules().withRoom(RoomRules.CS2.with(RoomRule.ROUND_TIME, 90)));
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config(LIVE), null)) {
            repository.save(map("dust2", 8));
            repository.save(own);
            repository.savePoint("dust2", "A", "world", 1, 2, 3, 4, 5, 6);
            repository.savePoint("dust2", "A", "world", 1, 2, 3, 4, 5, 7);
            repository.publish(new RoomDefinition("inferno", "Inferno", "inferno", 2, 10, 5, RoomDefinition.GameMode.DEFUSAL, true, true, 0, "", "", ""),
                    java.util.List.of(new SqlRoomTemplateRepository.PointRecord("inferno", "LOBBY", "world", 1, 2, 3, 0, 0, 0)));
        }
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config(LIVE), null)) {
            RoomDefinition back = repository.find("DUST2").orElseThrow();
            assertEquals(10, back.maxPlayers());
            assertEquals(90, back.rules().value(RoomRule.ROUND_TIME));
            assertEquals(7, repository.findPoint("dust2", "a").orElseThrow().radius());
            assertEquals(1, repository.findPoints("inferno", "").size());
            repository.delete("dust2");
            assertEquals(1, repository.loadAll().size());
        }
        assertEquals(DatabaseManager.SCHEMA_VERSION, number(LIVE, "select count(*) from schema_version"));
    }

    /** The other database has the new column already; that says nothing about this one. */
    @Test void theSecondDatabaseOnTheServerIsUpgradedAsWell() throws SQLException {
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config(TRIAL), null)) { repository.save(map("mirage", 4)); }
        run(LIVE, "create table schema_version (version int not null)", "insert into schema_version(version) values(1),(2),(3)",
                "create table room_templates (id varchar(64) primary key,display_name varchar(128) not null,map_template_id varchar(128) not null,min_players int not null,max_players int not null,target_wins int not null,mode varchar(32) not null,allow_mid_join boolean not null,allow_spectate boolean not null,stake_amount bigint not null,bounds_spec text not null,t_buyzone_spec text not null,ct_buyzone_spec text not null, freeze_ticks int not null default 0, round_ticks int not null default 0, bomb_ticks int not null default 0)",
                "create table arena_points (arena_id varchar(64) not null,point varchar(32) not null,world varchar(128) not null,x double not null,y double not null,z double not null,yaw float not null,pitch float not null,radius double not null,primary key(arena_id, point))",
                "insert into room_templates values('dust2','Dust II','dust2',2,10,13,'DEFUSAL',0,1,0,'','','',200,1200,800)");
        for (int start = 0; start < 2; start++) {
            try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config(LIVE), null)) {
                RoomDefinition old = repository.find("dust2").orElseThrow();
                assertEquals(60, old.rules().value(RoomRule.ROUND_TIME));
                repository.save(old);
                assertTrue(repository.find("mirage").isEmpty());
            }
        }
        assertEquals(1, number(LIVE, "select count(*) from information_schema.columns where table_schema='" + LIVE + "' and table_name='room_templates' and column_name='custom_rules'"));
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config(TRIAL), null)) {
            assertEquals(1, repository.loadAll().size());
        }
    }

    @Test void manyWritesAtOnceAllArrive() {
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config(LIVE), null)) {
            CompletableFuture<?>[] writes = new CompletableFuture[30];
            for (int i = 0; i < writes.length; i++) {
                int number = i;
                writes[i] = repository.database().execute(() -> repository.save(map("room" + number % 10, 2 + number % 10)));
            }
            CompletableFuture.allOf(writes).join();
            assertEquals(10, repository.loadAll().size());
        }
    }
}
