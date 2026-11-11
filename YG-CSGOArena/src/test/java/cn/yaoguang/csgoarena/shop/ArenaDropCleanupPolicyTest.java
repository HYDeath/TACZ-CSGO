package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaDropCleanupPolicyTest {

    private static final UUID ROOM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String BOUNDS = "de_dust2:0:60:0:100:80:100";

    @Test
    void removesOnlyRegisteredDropsInsideTheRoomAabb() {
        assertTrue(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 50, 64, 50, BOUNDS, true));
        assertTrue(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 0, 60, 0, BOUNDS, true));
        assertTrue(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 100, 80, 100, BOUNDS, true));
    }

    @Test
    void keepsDropsOutsideTheRoomAabb() {
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 150, 64, 50, BOUNDS, true));
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 50, 10, 50, BOUNDS, true));
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 50, 64, -1, BOUNDS, true));
    }

    @Test
    void neverWipesOtherWorldsOtherRoomsOrMissingBounds() {
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "lobby", 50, 64, 50, BOUNDS, true));
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, UUID.randomUUID(), "de_dust2", 50, 64, 50, BOUNDS, true));
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 50, 64, 50, "", true));
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 50, 64, 50, null, true));
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 50, 64, 50, "not-an-aabb", true));
    }

    @Test
    void goneEntitiesAndUnknownWorldsAreNotRemoved() {
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, "de_dust2", 50, 64, 50, BOUNDS, false));
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, ROOM, null, 50, 64, 50, BOUNDS, true));
    }

    @Test
    void doesNotScanOrRemoveUnrelatedRooms() {
        UUID otherRoom = UUID.fromString("22222222-2222-2222-2222-222222222222");
        String otherBounds = "other_world:0:0:0:10:10:10";
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, otherRoom, "other_world", 5, 5, 5, otherBounds, true));
        assertFalse(ArenaDropCleanupPolicy.shouldRemove(
                ROOM, otherRoom, "de_dust2", 50, 64, 50, BOUNDS, true));
    }
}
