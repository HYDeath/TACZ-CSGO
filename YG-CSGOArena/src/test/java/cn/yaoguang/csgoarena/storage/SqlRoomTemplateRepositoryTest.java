package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.RoomDefinition;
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
