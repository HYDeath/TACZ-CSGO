package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.ReconnectPort;
import cn.yaoguang.csgoarena.port.ReconnectPort.ClaimStatus;
import cn.yaoguang.csgoarena.port.ReconnectPort.Position;
import cn.yaoguang.csgoarena.port.ReconnectPort.Ticket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class FileReconnectTicketStoreTest {

    private static final Logger LOG = Logger.getLogger("test");

    @TempDir Path temp;
    private File dir;
    private FileReconnectTicketStore store;
    private final UUID playerId = UUID.randomUUID();
    private final UUID roomId = UUID.randomUUID();
    // Millisecond precision: the store persists epoch millis, so nanos would
    // break record equality after a round trip.
    private final Instant now = Instant.ofEpochMilli(System.currentTimeMillis());

    @BeforeEach
    void setUp() {
        dir = temp.resolve("tickets").toFile();
        store = new FileReconnectTicketStore(dir, LOG);
    }

    private Ticket ticket(String nonce, long revision, Instant expiresAt) {
        return new Ticket(roomId, "match-1", "round-3", playerId, Team.T, true,
                revision, nonce, now, expiresAt,
                new Position("world", 1.5, 64.0, -7.25, 90.0f, -5.0f));
    }

    @Test
    void saveAndPeekRoundTripsAllFields() {
        Ticket saved = ticket("n1", 7, now.plusSeconds(30));
        store.save(saved);
        Ticket loaded = store.peek(playerId, now).orElseThrow();
        assertEquals(saved, loaded);
    }

    @Test
    void aTicketOfADeathmatchSurvivesARestart() {
        Ticket saved = new Ticket(roomId, "match-1", "", playerId, Team.T, true,
                7, "n1", now, now.plusSeconds(30), null);
        store.save(saved);
        assertEquals(saved, new FileReconnectTicketStore(dir, LOG).peek(playerId, now).orElseThrow());
    }

    @Test
    void claimIsOneShot() {
        store.save(ticket("n1", 7, now.plusSeconds(30)));
        assertEquals(ClaimStatus.CLAIMED, store.claim(playerId, "match-1", 7, "n1", now).status());
        assertEquals(ClaimStatus.ALREADY_CLAIMED, store.claim(playerId, "match-1", 7, "n1", now).status());
    }

    @Test
    void acknowledgeConsumesTicketForever() {
        store.save(ticket("n1", 7, now.plusSeconds(30)));
        store.claim(playerId, "match-1", 7, "n1", now);
        store.acknowledge(playerId, "n1");
        assertTrue(store.peek(playerId, now).isEmpty());
        assertEquals(ClaimStatus.NOT_FOUND, store.claim(playerId, "match-1", 7, "n1", now).status());
    }

    @Test
    void claimRejectsWrongNonceMatchOrRevision() {
        store.save(ticket("n1", 7, now.plusSeconds(30)));
        assertEquals(ClaimStatus.MISMATCH, store.claim(playerId, "match-1", 7, "other", now).status());
        assertEquals(ClaimStatus.MISMATCH, store.claim(playerId, "match-2", 7, "n1", now).status());
        assertEquals(ClaimStatus.MISMATCH, store.claim(playerId, "match-1", 8, "n1", now).status());
        // Ticket is untouched by mismatches and still claimable
        assertEquals(ClaimStatus.CLAIMED, store.claim(playerId, "match-1", 7, "n1", now).status());
    }

    @Test
    void claimRejectsAndRemovesExpiredTicket() {
        store.save(ticket("n1", 7, now.minusSeconds(1)));
        assertEquals(ClaimStatus.EXPIRED, store.claim(playerId, "match-1", 7, "n1", now).status());
        assertEquals(ClaimStatus.NOT_FOUND, store.claim(playerId, "match-1", 7, "n1", now).status());
        assertTrue(store.peek(playerId, now).isEmpty());
    }

    @Test
    void peekRemovesExpiredTicket() {
        store.save(ticket("n1", 7, now.minusSeconds(1)));
        assertTrue(store.peek(playerId, now).isEmpty());
        assertEquals(0, dir.listFiles((d, name) -> name.endsWith(".properties")).length);
    }

    @Test
    void releaseClaimAllowsRetry() {
        store.save(ticket("n1", 7, now.plusSeconds(30)));
        store.claim(playerId, "match-1", 7, "n1", now);
        store.releaseClaim(playerId, "n1");
        assertEquals(ClaimStatus.CLAIMED, store.claim(playerId, "match-1", 7, "n1", now).status());
    }

    @Test
    void newSaveReplacesOldNonce() {
        store.save(ticket("n1", 7, now.plusSeconds(30)));
        store.save(ticket("n2", 9, now.plusSeconds(30)));
        assertEquals(ClaimStatus.MISMATCH, store.claim(playerId, "match-1", 7, "n1", now).status());
        assertEquals(ClaimStatus.CLAIMED, store.claim(playerId, "match-1", 9, "n2", now).status());
    }

    @Test
    void unexpiredTicketSurvivesRestart() {
        Ticket saved = ticket("n1", 7, now.plusSeconds(3600));
        store.save(saved);
        FileReconnectTicketStore reopened = new FileReconnectTicketStore(dir, LOG);
        assertEquals(saved, reopened.peek(playerId, now).orElseThrow());
    }

    @Test
    void claimedFlagSurvivesRestartSoTicketsCannotBeReplayed() {
        store.save(ticket("n1", 7, now.plusSeconds(3600)));
        store.claim(playerId, "match-1", 7, "n1", now);
        FileReconnectTicketStore reopened = new FileReconnectTicketStore(dir, LOG);
        assertEquals(ClaimStatus.ALREADY_CLAIMED,
                reopened.claim(playerId, "match-1", 7, "n1", now).status());
    }

    @Test
    void expiredTicketsAreDroppedOnLoad() {
        store.save(ticket("n1", 7, now.minusSeconds(60)));
        FileReconnectTicketStore reopened = new FileReconnectTicketStore(dir, LOG);
        assertTrue(reopened.peek(playerId, now).isEmpty());
        assertEquals(0, dir.listFiles((d, name) -> name.endsWith(".properties")).length);
    }

    @Test
    void corruptTicketFilesAreDroppedNotFatal() throws Exception {
        store.save(ticket("n1", 7, now.plusSeconds(3600)));
        java.nio.file.Files.writeString(dir.toPath().resolve(playerId + ".properties"), "garbage=");
        FileReconnectTicketStore reopened = new FileReconnectTicketStore(dir, LOG);
        assertTrue(reopened.peek(playerId, now).isEmpty());
    }

    @Test
    void ticketWithoutPositionRoundTrips() {
        Ticket saved = new Ticket(roomId, "match-1", "round-3", playerId, Team.CT, false,
                4, "n9", now, now.plusSeconds(30), null);
        store.save(saved);
        FileReconnectTicketStore reopened = new FileReconnectTicketStore(dir, LOG);
        Ticket loaded = reopened.peek(playerId, now).orElseThrow();
        assertEquals(saved, loaded);
        assertNull(loaded.position());
    }

    @Test
    void removeDeletesTicket() {
        store.save(ticket("n1", 7, now.plusSeconds(30)));
        store.remove(playerId);
        assertTrue(store.peek(playerId, now).isEmpty());
        assertEquals(ClaimStatus.NOT_FOUND, store.claim(playerId, "match-1", 7, "n1", now).status());
    }
}
