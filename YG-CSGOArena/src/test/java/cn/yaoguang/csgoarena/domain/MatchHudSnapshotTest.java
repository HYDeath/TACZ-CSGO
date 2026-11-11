package cn.yaoguang.csgoarena.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MatchHudSnapshotTest {

    @Test
    void facesAreSortedCappedAndMarkDeath() {
        Map<UUID, String> names = new LinkedHashMap<>();
        Map<UUID, Boolean> alive = new LinkedHashMap<>();
        UUID dead = UUID.fromString("00000000-0000-0000-0000-000000000002");
        names.put(UUID.fromString("00000000-0000-0000-0000-000000000003"), "ct_b");
        names.put(dead, "ct_a");
        alive.put(dead, false);
        alive.put(UUID.fromString("00000000-0000-0000-0000-000000000003"), true);
        var faces = MatchHudSnapshot.faces(names, alive, dead);
        assertEquals(2, faces.size());
        assertEquals("ct_a", faces.get(0).name());
        assertFalse(faces.get(0).alive());
        assertTrue(faces.get(0).hasBomb());
        assertTrue(faces.get(1).alive());
        assertFalse(faces.get(1).hasBomb());
    }

    @Test
    void bombCountdownUsesPlantedAt() {
        Instant planted = Instant.parse("2026-08-30T00:00:00Z");
        assertEquals(35, MatchHudSnapshot.bombSecondsLeft(planted, 40 * 20, planted.plusSeconds(5)));
        assertEquals(0, MatchHudSnapshot.bombSecondsLeft(planted, 40 * 20, planted.plusSeconds(80)));
    }

    @Test
    void hiddenSnapshotIsInactive() {
        assertFalse(MatchHudSnapshot.hidden().active());
        assertTrue(MatchHudSnapshot.hidden().terrorists().isEmpty());
    }
}
