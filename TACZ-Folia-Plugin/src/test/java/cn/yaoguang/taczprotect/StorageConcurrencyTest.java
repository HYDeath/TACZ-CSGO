package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.domain.EligibilitySnapshot;
import cn.yaoguang.taczprotect.storage.SqliteStorageBackend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

class StorageConcurrencyTest {
    @TempDir Path temp;

    @Test
    void concurrentRenewalsOfOnePlayerAllApplyWithoutBusyErrors() throws Exception {
        var storage = new SqliteStorageBackend(temp.resolve("c.db"));
        storage.initialize();
        var snapshot = new EligibilitySnapshot();
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        int writers = 16;
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(writers)) {
            var futures = new ArrayList<Future<?>>();
            for (int i = 0; i < writers; i++) {
                String key = "op-" + i;
                futures.add(pool.submit(() -> {
                    start.await();
                    // Bypass the snapshot lock on purpose for half of them: SQLite itself must serialize.
                    if (key.hashCode() % 2 == 0) storage.transactRenew(id, Duration.ofDays(1), key, now);
                    else snapshot.write(() -> storage.transactRenew(id, Duration.ofDays(1), key, now));
                    return null;
                }));
            }
            start.countDown();
            for (var f : futures) f.get();
        }
        assertEquals(now.plus(Duration.ofDays(writers)), storage.find(id).orElseThrow().activeUntil());
    }

    @Test
    void autoRenewCannotBeEnabledWithoutARecord() {
        var storage = new SqliteStorageBackend(temp.resolve("a.db"));
        storage.initialize();
        UUID id = UUID.randomUUID();
        assertFalse(storage.setAutoRenew(id, true));
        assertFalse(storage.isAutoRenew(id));
        storage.transactRenew(id, Duration.ofDays(1), "buy", Instant.EPOCH);
        assertTrue(storage.setAutoRenew(id, true));
        assertTrue(storage.isAutoRenew(id));
    }
}
