package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TdmRespawnServiceTest {

    private final TdmRespawnService service = new TdmRespawnService();
    private final UUID player = UUID.randomUUID();
    private final UUID room = UUID.randomUUID();

    @Test
    void issueThenClaimSucceedsExactlyOnce() {
        service.issue(player, room, 5L);
        assertTrue(service.claim(player, room, 5L).isPresent());
        assertTrue(service.claim(player, room, 5L).isEmpty(), "claim must be one-shot");
    }

    @Test
    void claimRejectsWrongRoom() {
        service.issue(player, room, 5L);
        assertTrue(service.claim(player, UUID.randomUUID(), 5L).isEmpty());
        assertTrue(service.claim(player, room, 5L).isPresent(), "ticket must survive a foreign claim");
    }

    @Test
    void claimRejectsOldMatchGeneration() {
        service.issue(player, room, 5L);
        assertTrue(service.claim(player, room, 6L).isEmpty(), "next match must not consume old tickets");
        assertTrue(service.claim(player, room, 4L).isEmpty());
    }

    @Test
    void newDeathReplacesOutstandingTicket() {
        var first = service.issue(player, room, 5L);
        var second = service.issue(player, room, 5L);
        assertNotEquals(first.nonce(), second.nonce());
        assertEquals(second, service.claim(player, room, 5L).orElseThrow());
    }

    @Test
    void cancelRoomSweepsAllRoomTickets() {
        UUID other = UUID.randomUUID();
        UUID otherRoom = UUID.randomUUID();
        service.issue(player, room, 5L);
        service.issue(other, otherRoom, 9L);
        service.cancelRoom(room);
        assertTrue(service.claim(player, room, 5L).isEmpty());
        assertTrue(service.claim(other, otherRoom, 9L).isPresent(), "other rooms unaffected");
    }

    @Test
    void cancelPlayerRemovesOnlyThatTicket() {
        UUID other = UUID.randomUUID();
        service.issue(player, room, 5L);
        service.issue(other, room, 5L);
        service.cancel(player);
        assertTrue(service.claim(player, room, 5L).isEmpty());
        assertTrue(service.claim(other, room, 5L).isPresent());
    }
}
