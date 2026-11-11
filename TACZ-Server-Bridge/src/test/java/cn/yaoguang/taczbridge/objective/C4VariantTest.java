package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4VariantTest {
    @Test
    void bothVariantsPlantButOnlyDestroyDigsTerrain() {
        assertTrue(C4Variant.isPlantable("lrtactical:c4"));
        assertTrue(C4Variant.isPlantable("lrtactical:c4_destroy"));
        assertFalse(C4Variant.isPlantable("lrtactical:m67"));
        assertFalse(C4Variant.isPlantable(null));

        assertFalse(C4Variant.destroysTerrain("lrtactical:c4"));
        assertTrue(C4Variant.destroysTerrain("lrtactical:c4_destroy"));
        assertFalse(C4Variant.destroysTerrain(null));
    }

    @Test
    void displayNameAndPermissionAreStable() {
        assertEquals("C4-破坏", C4Variant.DESTROY_DISPLAY_NAME);
        assertEquals("taczbridge.c4.destroy", C4Variant.DESTROY_PERMISSION);
    }

    @Test
    void standardC4IsNeverRefusedByTheDestroyRules() {
        assertNull(C4Variant.plantDenial(false, false, true, true, true, false));
    }

    @Test
    void destroyPlantNeedsPermissionAndIsRefusedInTheArenaABlockedWorldAndWithoutResidence() {
        assertNull(C4Variant.plantDenial(true, true, false, false, false, false));
        assertNull(C4Variant.plantDenial(true, true, false, false, true, true));

        assertTrue(C4Variant.plantDenial(true, false, false, false, false, true).contains("权限"));
        assertTrue(C4Variant.plantDenial(true, true, true, false, true, true).contains("竞技场"));
        assertTrue(C4Variant.plantDenial(true, true, false, true, true, true).contains("世界"));
        assertTrue(C4Variant.plantDenial(true, true, false, false, true, false).contains("Residence"));

        assertTrue(C4Variant.plantDenial(true, false, true, true, true, false).contains("权限"));
        assertTrue(C4Variant.plantDenial(true, true, true, true, true, false).contains("竞技场"));
    }

    @Test
    void blockedWorldsAreCaseInsensitiveAndAnEmptyListBlocksNothing() {
        assertFalse(C4Variant.worldBlocked("dust2", List.of()));
        assertFalse(C4Variant.worldBlocked("dust2", null));
        assertFalse(C4Variant.worldBlocked(null, List.of("dust2")));
        assertFalse(C4Variant.worldBlocked("", List.of("dust2")));
        assertFalse(C4Variant.worldBlocked("world", List.of("dust2", "inferno")));
        assertTrue(C4Variant.worldBlocked("Dust2", List.of("dust2")));
        assertTrue(C4Variant.worldBlocked("inferno", List.of("dust2", "Inferno")));
    }

    @Test
    void chunkOutsideBlastIgnoresChunksBeyondTheRadiusCorners() {
        // Origin in the middle of chunk (0, 0), radius 20: the 3x3 chunks around it are reachable...
        assertFalse(C4TerrainDestruction.chunkOutsideBlast(1, 0, 8.0, 8.0, 20.0));
        assertFalse(C4TerrainDestruction.chunkOutsideBlast(-1, -1, 8.0, 8.0, 20.0));
        // ...but a chunk whose nearest corner is 24+ blocks away is not.
        assertTrue(C4TerrainDestruction.chunkOutsideBlast(2, 2, 8.0, 8.0, 20.0));
        assertFalse(C4TerrainDestruction.chunkOutsideBlast(0, 0, 8.0, 8.0, 1.0));
    }
}
