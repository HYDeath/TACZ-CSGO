package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TaczClientPresenceServiceTest {

    @Test
    void markAndForget() {
        var store = new TaczClientPresenceService();
        UUID id = UUID.randomUUID();
        assertFalse(store.hasConfirmedHandshake(id));
        store.markConfirmed(id);
        assertTrue(store.hasConfirmedHandshake(id));
        store.forget(id);
        assertFalse(store.hasConfirmedHandshake(id));
    }
}
