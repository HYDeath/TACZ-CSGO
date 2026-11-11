package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaMapEditServiceTest {
    @Test
    void beginLocksMapAndConfirmReleases() {
        MapLeaseRegistry leases = new MapLeaseRegistry();
        ArenaMapEditService edits = new ArenaMapEditService(leases);
        UUID admin = UUID.randomUUID();
        assertNull(edits.begin(admin, "dust2"));
        assertTrue(edits.isEditing(admin));
        assertTrue(leases.lease("dust2").isPresent());
        assertNotNull(edits.begin(UUID.randomUUID(), "dust2"));
        assertNull(edits.confirm(admin));
        assertFalse(edits.isEditing(admin));
        assertTrue(leases.lease("dust2").isEmpty());
    }
}
