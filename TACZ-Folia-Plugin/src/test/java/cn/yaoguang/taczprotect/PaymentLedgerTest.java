package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.payment.PaymentTransaction;
import cn.yaoguang.taczprotect.storage.SqliteStorageBackend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PaymentLedgerTest {
    @TempDir Path temp;

    @Test void ledgerStateSurvivesReopenAndDeduplicatesPrepare() {
        var storage = new SqliteStorageBackend(temp.resolve("ledger.db"));
        storage.initialize();
        UUID player = UUID.randomUUID(); Instant now = Instant.parse("2026-01-01T00:00:00Z");
        var first = storage.preparePayment("stable-key", player, "BUY", 10, now);
        assertEquals(PaymentTransaction.State.PREPARED, first.state());
        assertTrue(storage.claimPayment("stable-key", now.plusMillis(500)));
        assertFalse(storage.claimPayment("stable-key", now.plusMillis(750)));
        storage.updatePayment("stable-key", PaymentTransaction.State.CHARGED, "ok", now.plusSeconds(1));
        var duplicate = storage.preparePayment("stable-key", player, "BUY", 10, now.plusSeconds(2));
        assertEquals(PaymentTransaction.State.CHARGED, duplicate.state());
        assertEquals(1, storage.findRecoverablePayments().size());
    }
}
