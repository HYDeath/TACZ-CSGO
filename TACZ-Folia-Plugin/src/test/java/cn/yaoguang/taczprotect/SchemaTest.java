package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.storage.SqliteStorageBackend;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SchemaTest {
    @Test
    void referenceSchemaMatchesRuntimeDdl() throws Exception {
        String sql = Files.readString(Path.of("schema.sql")).lines()
                .filter(l -> !l.strip().startsWith("--")).reduce("", String::concat);
        var statements = Arrays.stream(sql.split(";"))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .toList();
        assertEquals(SqliteStorageBackend.SCHEMA, statements);
    }
}
