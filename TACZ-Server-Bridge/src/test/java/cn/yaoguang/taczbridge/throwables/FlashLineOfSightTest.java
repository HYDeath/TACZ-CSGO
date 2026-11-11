package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlashLineOfSightTest {
    @Test void blockerBetweenEndpointsOccludes() {
        assertTrue(FlashLineOfSight.crossesBlockingVoxel(0.2, 0.5, 0.5, 4.8, 0.5, 0.5,
                (x, y, z) -> x == 2 && y == 0 && z == 0));
    }

    @Test void endpointVoxelIsNotTreatedAsCover() {
        assertFalse(FlashLineOfSight.crossesBlockingVoxel(0.2, 0.5, 0.5, 4.8, 0.5, 0.5,
                (x, y, z) -> x == 4 && y == 0 && z == 0));
    }

    @Test void diagonalTraversalVisitsBlockingVoxel() {
        assertTrue(FlashLineOfSight.crossesBlockingVoxel(0.1, 0.1, 0.1, 3.9, 3.9, 3.9,
                (x, y, z) -> x == 2 && y == 2 && z == 2));
    }

    @Test void exposeWalksOutOfTheStartingSolidTowardTheEye() {
        FlashLineOfSight.VoxelBlocker wall = (x, y, z) -> x <= 0 && y == 0 && z == 0;
        double[] exposed = FlashLineOfSight.expose(-0.2, 0.5, 0.5, 1.8, 0.5, 0.5, wall);
        assertFalse(wall.blocks((int) Math.floor(exposed[0]), (int) Math.floor(exposed[1]),
                (int) Math.floor(exposed[2])));
        assertTrue(exposed[0] > 0.0);
    }

    @Test void airOriginIsLeftAlone() {
        double[] exposed = FlashLineOfSight.expose(0.4, 0.5, 0.5, 3.0, 0.5, 0.5,
                (x, y, z) -> x == 2);
        assertEquals(0.4, exposed[0], 1.0e-9);
        assertEquals(0.5, exposed[1], 1.0e-9);
        assertEquals(0.5, exposed[2], 1.0e-9);
    }
}
