package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.storage.SqliteStorageBackend;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.time.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SqliteStorageTest {
    @Test void renewalIsIdempotentByOperationKey() throws Exception {
        var file=Files.createTempFile("taczprotect",".db"); var db=new SqliteStorageBackend(file); db.initialize();
        var id=UUID.randomUUID(); var now=Instant.parse("2026-01-01T00:00:00Z");
        var first=db.transactRenew(id,Duration.ofDays(1),"operation-1",now);
        var second=db.transactRenew(id,Duration.ofDays(1),"operation-1",now.plusSeconds(2));
        assertEquals(first.activeUntil(),second.activeUntil()); assertEquals(first,db.find(id).orElseThrow()); assertEquals(1, db.findAll().size()); db.close(); Files.deleteIfExists(file);
    }
}
