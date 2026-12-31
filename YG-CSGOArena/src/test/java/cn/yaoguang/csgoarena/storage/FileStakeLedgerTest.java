package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.StakeEscrow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class FileStakeLedgerTest {

    private static final Logger LOG = Logger.getLogger("test");

    @TempDir Path temp;
    private File root;
    private FileStakeLedger ledger;
    private final UUID roomId = UUID.randomUUID();
    private final UUID playerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        root = temp.resolve("stakes").toFile();
        ledger = new FileStakeLedger(root, LOG);
    }

    private StakeEscrow confirmed() {
        StakeEscrow e = new StakeEscrow(FileStakeLedger.escrowId(roomId, playerId),
                roomId, playerId, 500, "");
        e.offer("p"); e.submitForConfirmation("p"); e.confirm("p");
        return e;
    }

    @Test
    void savedEscrowRoundTripsWithVersionMatchAndAudit() {
        StakeEscrow e = confirmed();
        e.lock("match-9", "system");
        ledger.save(e);

        FileStakeLedger reopened = new FileStakeLedger(root, LOG);
        StakeEscrow loaded = reopened.find(roomId, playerId).orElseThrow();
        assertEquals(StakeEscrow.State.LOCKED, loaded.state());
        assertEquals(e.stakeVersion(), loaded.stakeVersion());
        assertEquals("match-9", loaded.matchId());
        assertEquals(500, loaded.amount());
        assertEquals(e.audit(), loaded.audit());
    }

    @Test
    void unterminatedEscrowsSurviveRestartForCrashRecovery() {
        ledger.save(confirmed());
        FileStakeLedger reopened = new FileStakeLedger(root, LOG);
        assertEquals(1, reopened.byRoom(roomId).size());
        assertEquals(StakeEscrow.State.CONFIRMED, reopened.find(roomId, playerId).orElseThrow().state());
    }

    @Test
    void terminalEscrowsAreArchivedNotReloaded() {
        StakeEscrow e = confirmed();
        e.refund("p", "cancel");
        ledger.save(e);
        assertTrue(ledger.find(roomId, playerId).isEmpty());
        FileStakeLedger reopened = new FileStakeLedger(root, LOG);
        assertTrue(reopened.find(roomId, playerId).isEmpty(), "terminal escrows never resurrect");
        File[] history = new File(root, "history").listFiles((d, n) -> n.endsWith(".properties"));
        assertNotNull(history);
        assertEquals(1, history.length, "terminal escrow is kept as audit history");
    }

    @Test
    void whatIsOverIsArchivedByTheNextStartWhenTheHistoryCannotBeWritten() throws java.io.IOException {
        StakeEscrow e = confirmed();
        ledger.save(e);
        java.nio.file.Files.delete(new File(root, "history").toPath());
        java.nio.file.Files.writeString(new File(root, "history").toPath(), "");
        e.refund("p", "cancel");
        ledger.save(e);
        assertTrue(ledger.find(roomId, playerId).isEmpty());

        java.nio.file.Files.delete(new File(root, "history").toPath());
        assertTrue(new FileStakeLedger(root, LOG).find(roomId, playerId).isEmpty(), "it does not come back");
        assertEquals(1, new File(root, "history").list().length);
        assertEquals(0, new File(root, "active").list().length);
    }

    @Test
    void byRoomOnlyReturnsThatRoomsEscrows() {
        ledger.save(confirmed());
        UUID otherRoom = UUID.randomUUID();
        StakeEscrow other = new StakeEscrow(FileStakeLedger.escrowId(otherRoom, playerId),
                otherRoom, playerId, 300, "");
        other.offer("p");
        ledger.save(other);
        assertEquals(1, ledger.byRoom(roomId).size());
        assertEquals(1, ledger.byRoom(otherRoom).size());
    }

    @Test
    void itemSnapshotStakesRoundTrip() {
        UUID itemPlayer = UUID.randomUUID();
        StakeEscrow e = new StakeEscrow(FileStakeLedger.escrowId(roomId, itemPlayer),
                roomId, itemPlayer, 0, "netherite_sword{unbreaking:3}");
        e.offer("p");
        ledger.save(e);
        FileStakeLedger reopened = new FileStakeLedger(root, LOG);
        assertEquals("netherite_sword{unbreaking:3}",
                reopened.find(roomId, itemPlayer).orElseThrow().itemSnapshot());
    }
}
