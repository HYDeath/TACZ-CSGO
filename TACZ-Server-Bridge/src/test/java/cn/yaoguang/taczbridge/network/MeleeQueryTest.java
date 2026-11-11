package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeleeQueryTest {
    @Test
    void staleMeleeBoxIsOutsideTheTickingRegion() {
        int homeX = Math.floorDiv(15735, 16);
        int homeZ = Math.floorDiv(-15811, 16);
        MeleeQuery.ChunkOwner home = (chunkX, chunkZ) ->
                Math.abs(chunkX - homeX) <= 8 && Math.abs(chunkZ - homeZ) <= 8;

        assertFalse(MeleeQuery.owned(
                -129610.0, 115.36, 191905.94,
                0.015, 0.074, 0.997,
                3.5, 0.4, home));
        assertTrue(MeleeQuery.owned(
                15735.5, 80.0, -15811.5,
                0.0, 0.0, 1.0,
                3.5, 0.4, home));
    }

    @Test
    void rayThatCrossesAnUnownedChunkIsRejected() {
        MeleeQuery.ChunkOwner onlyOrigin = (chunkX, chunkZ) -> chunkX == 0 && chunkZ == 0;
        assertTrue(MeleeQuery.owned(8.0, 64.0, 8.0, 0.0, 0.0, 1.0, 3.5, 0.4, onlyOrigin));
        assertFalse(MeleeQuery.owned(15.9, 64.0, 8.0, 1.0, 0.0, 0.0, 3.5, 0.4, onlyOrigin));
    }

    @Test
    void negativeChunkBoundaryUsesFloorDivision() {
        MeleeQuery.ChunkOwner onlyNeg = (chunkX, chunkZ) -> chunkX == -1 && chunkZ == -1;
        assertTrue(MeleeQuery.owned(-8.0, 64.0, -8.0, 0.0, 0.0, 1.0, 3.5, 0.4, onlyNeg));
        assertFalse(MeleeQuery.owned(-0.2, 64.0, -8.0, -1.0, 0.0, 0.0, 3.5, 0.4, onlyNeg));
        assertEquals(-1, MeleeQuery.chunk(-0.1));
        assertEquals(-1, MeleeQuery.chunk(-16.0));
        assertEquals(-2, MeleeQuery.chunk(-16.1));
    }
}
