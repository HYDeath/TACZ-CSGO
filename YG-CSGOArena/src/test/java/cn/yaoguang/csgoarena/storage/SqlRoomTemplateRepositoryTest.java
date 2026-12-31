package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.RoomRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class SqlRoomTemplateRepositoryTest {
    @TempDir Path temp;

    @Test void sqliteCrudSurvivesRestartAndUpserts() {
        StorageConfig config = sqlite("crud.db");
        RoomDefinition first = room("dust2", "Dust II", 10);
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile())) {
            repository.save(first);
            repository.save(room("dust2", "Dust II Updated", 12));
            repository.savePoint("dust2", "A", "world", 1, 2, 3, 4, 5, 6);
            assertEquals("Dust II Updated", repository.find("DUST2").orElseThrow().displayName());
            assertEquals(12, repository.find("dust2").orElseThrow().maxPlayers());
            assertEquals(6, repository.findPoint("DUST2", "a").orElseThrow().radius());
        }
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile())) {
            assertEquals(1, repository.loadAll().size());
            assertTrue(repository.findPoint("dust2", "A").isPresent());
            repository.delete("DUST2");
            assertTrue(repository.loadAll().isEmpty());
            assertTrue(repository.findPoint("dust2", "A").isEmpty());
        }
    }

    @Test void migrationsAreIdempotent() throws Exception {
        StorageConfig config = sqlite("migration.db");
        try (SqlRoomTemplateRepository ignored = new SqlRoomTemplateRepository(config, temp.toFile())) {}
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile());
             Connection c = repository.database().dataSource().getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("select max(version), count(*) from schema_version")) {
            assertTrue(rs.next());
            assertEquals(DatabaseManager.SCHEMA_VERSION, rs.getInt(1));
            assertEquals(DatabaseManager.SCHEMA_VERSION, rs.getInt(2));
        }
    }

    /** The database of a server that ran the version before the custom rules. */
    @Test void aServerOfTheVersionBeforeKeepsItsMaps() throws Exception {
        try (Connection c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + temp.resolve("v3.db"));
             Statement st = c.createStatement()) {
            st.executeUpdate("create table schema_version (version int not null)");
            st.executeUpdate("insert into schema_version(version) values(1),(2),(3)");
            st.executeUpdate("create table room_templates (id varchar(64) primary key,display_name varchar(128) not null,map_template_id varchar(128) not null,min_players int not null,max_players int not null,target_wins int not null,mode varchar(32) not null,allow_mid_join boolean not null,allow_spectate boolean not null,stake_amount bigint not null,bounds_spec text not null,t_buyzone_spec text not null,ct_buyzone_spec text not null, freeze_ticks int not null default 0, round_ticks int not null default 0, bomb_ticks int not null default 0)");
            st.executeUpdate("create table arena_points (arena_id varchar(64) not null,point varchar(32) not null,world varchar(128) not null,x double not null,y double not null,z double not null,yaw float not null,pitch float not null,radius double not null,primary key(arena_id, point))");
            st.executeUpdate("insert into room_templates values('dust2','Dust II','dust2',2,10,13,'DEFUSAL',0,1,0,'','','',200,1200,800)");
        }
        StorageConfig config = sqlite("v3.db");
        for (int start = 0; start < 2; start++) {
            try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile())) {
                RoomDefinition map = repository.find("dust2").orElseThrow();
                assertEquals(10, map.rules().value(RoomRule.FREEZE_TIME));
                assertEquals(60, map.rules().value(RoomRule.ROUND_TIME));
                repository.save(map);
            }
        }
    }

    @Test void concurrentWritesSerializeAndCloseRejectsNewWork() {
        StorageConfig config = sqlite("concurrent.db");
        SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile());
        CompletableFuture<?>[] writes = new CompletableFuture[30];
        for (int i = 0; i < writes.length; i++) {
            int value = i;
            writes[i] = repository.database().execute(() -> repository.save(room("room" + value, "Room " + value, 10)));
        }
        CompletableFuture.allOf(writes).join();
        assertEquals(30, repository.loadAll().size());
        repository.close();
        assertThrows(Exception.class, () -> repository.database().execute(() -> {}).join());
    }

    @Test void newerSchemaFailsFast() throws Exception {
        StorageConfig config = sqlite("future.db");
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile());
             Connection c = repository.database().dataSource().getConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("insert into schema_version(version) values(999)");
        }
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new SqlRoomTemplateRepository(config, temp.toFile()));
        assertTrue(error.getMessage().contains("migrate"));
    }

    @Test void publishPersistsDefinitionAndPointsAtomically() {
        StorageConfig config = sqlite("publish.db");
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile())) {
            repository.savePoint("inferno", "STALE", "world", 9, 9, 9, 0, 0, 0);
            repository.publish(template("inferno", "Inferno", 10), java.util.List.of(
                    point("inferno", "LOBBY"), point("inferno", "A"), point("inferno", "BOMB_RESET")));
            assertTrue(repository.find("inferno").isPresent());
            assertEquals(3, repository.findPoints("inferno", "").size(), "publish replaces the whole point set");
            assertTrue(repository.findPoint("inferno", "STALE").isEmpty(), "stale points are removed in the same tx");
        }
    }

    @Test void failedPublishRollsBackEverything() {
        StorageConfig config = sqlite("rollback.db");
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile())) {
            var broken = new SqlRoomTemplateRepository.PointRecord("inferno", "B", null, 0, 0, 0, 0, 0, 0);
            assertThrows(IllegalStateException.class, () -> repository.publish(
                    template("inferno", "Inferno", 10), java.util.List.of(point("inferno", "LOBBY"), broken)));
            assertTrue(repository.find("inferno").isEmpty(), "definition must not survive a failed publish");
            assertTrue(repository.findPoints("inferno", "").isEmpty(), "no half-written point set");
        }
    }

    @Test void publishRejectsPointsFromAnotherTemplate() {
        StorageConfig config = sqlite("foreign.db");
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile())) {
            assertThrows(IllegalArgumentException.class, () -> repository.publish(
                    template("inferno", "Inferno", 10), java.util.List.of(point("dust2", "LOBBY"))));
            assertTrue(repository.find("inferno").isEmpty());
        }
    }

    /** Definition whose point namespace (mapTemplateId) equals its id, like draft publishes. */
    private static RoomDefinition template(String id, String name, int maxPlayers) {
        return new RoomDefinition(id, name, id, 2, maxPlayers, 5,
                RoomDefinition.GameMode.DEFUSAL, true, true, 0, "", "", "");
    }

    @Test void customTimingsRoundTripAndLegacyRowsKeepModeDefaults() throws Exception {
        StorageConfig config = sqlite("timings.db");
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(config, temp.toFile())) {
            RoomDefinition custom = new RoomDefinition("fast", "Fast", "world", 2, 4,
                    cn.yaoguang.csgoarena.domain.MatchRules.competitive(8).withTimings(5 * 20, 60 * 20, 25 * 20),
                    RoomDefinition.GameMode.DEFUSAL, true, true, 0, true, "", "", "");
            repository.save(custom);
            RoomDefinition loaded = repository.find("fast").orElseThrow();
            assertEquals(5 * 20, loaded.rules().freezeTicks());
            assertEquals(60 * 20, loaded.rules().roundTicks());
            assertEquals(25 * 20, loaded.rules().bombTicks());

            // Legacy row: timings columns forced to 0 → mode defaults, unchanged behavior.
            repository.save(room("legacy", "Legacy", 10));
            try (Connection c = repository.database().dataSource().getConnection(); Statement st = c.createStatement()) {
                st.executeUpdate("update room_templates set freeze_ticks=0, round_ticks=0, bomb_ticks=0 where id='legacy'");
            }
            RoomDefinition legacy = repository.find("legacy").orElseThrow();
            RoomDefinition defaults = room("legacy", "Legacy", 10);
            assertEquals(defaults.rules().freezeTicks(), legacy.rules().freezeTicks());
            assertEquals(defaults.rules().roundTicks(), legacy.rules().roundTicks());
            assertEquals(defaults.rules().bombTicks(), legacy.rules().bombTicks());
        }
    }

    @Test void customRulesRoundTripAndRowsFromBeforeThemStillLoad() throws Exception {
        try (SqlRoomTemplateRepository repository = new SqlRoomTemplateRepository(sqlite("rules.db"), temp.toFile())) {
            RoomDefinition plain = room("old", "Old", 10);
            RoomDefinition custom = plain.withRules(plain.rules().withRoom(plain.rules().room()
                    .with(RoomRule.FRIENDLY_FIRE_GUNS, 0).with(RoomRule.ROUND_TIME, 115)));
            repository.save(custom);
            assertEquals(custom.rules(), repository.find("old").orElseThrow().rules());

            // As the version before the custom rules left it: once with the standard times, once with its own.
            for (int[] times : new int[][]{{15, 115, 40}, {5, 60, 25}}) {
                try (Connection c = repository.database().dataSource().getConnection(); Statement st = c.createStatement()) {
                    st.executeUpdate("update room_templates set custom_rules=null, freeze_ticks=" + times[0] * 20
                            + ", round_ticks=" + times[1] * 20 + ", bomb_ticks=" + times[2] * 20 + " where id='old'");
                }
                try (SqlRoomTemplateRepository reopened = new SqlRoomTemplateRepository(sqlite("rules.db"), temp.toFile())) {
                    RoomDefinition loaded = reopened.find("old").orElseThrow();
                    assertEquals(times[0] * 20, loaded.rules().freezeTicks());
                    assertEquals(times[1] * 20, loaded.rules().roundTicks());
                    assertEquals(times[2] * 20, loaded.rules().bombTicks());
                    assertEquals(times[0] != 15, loaded.rules().room().own(RoomRule.FREEZE_TIME).isPresent());
                    assertEquals(33, loaded.rules().value(RoomRule.FRIENDLY_FIRE_GUNS));
                }
            }
        }
    }

    private static SqlRoomTemplateRepository.PointRecord point(String arena, String name) {
        return new SqlRoomTemplateRepository.PointRecord(arena, name, "world", 1, 2, 3, 0, 0, 0);
    }

    private static StorageConfig sqlite(String file) {
        return new StorageConfig(StorageConfig.Type.SQLITE, file, "localhost", 3306, "db", "", "", 5);
    }

    private static RoomDefinition room(String id, String name, int maxPlayers) {
        return new RoomDefinition(id, name, "world", 2, maxPlayers, 5,
                RoomDefinition.GameMode.DEFUSAL, true, true, 0, "", "", "");
    }
}
