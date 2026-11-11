package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmokeGeometryTest {
    @Test void edgeContactDoesNotHideTarget() {
        assertFalse(SmokeGeometry.blocksView(-2.1, 1.6, 2.2, 2.1, 1.6, 2.2, 0, 1, 0, 2));
    }

    @Test void deepSmokeStillBlocksView() {
        assertTrue(SmokeGeometry.blocksView(-5, 1.6, 0, 5, 1.6, 0, 0, 1, 0, 2));
    }

    @Test void smokeBehindTargetDoesNotBlockView() {
        assertFalse(SmokeGeometry.blocksView(0, 1.6, 0, 4, 1.6, 0, 8, 1, 0, 2));
    }

    @Test void tangentContactIsTooThinToHideTarget() {
        assertFalse(SmokeGeometry.blocksView(-5, 3, 0, 5, 3, 0, 0, 1, 0, 2));
    }

    @Test void occupancyIsOneAtCenterAndZeroOutside() {
        assertTrue(SmokeGeometry.occupancy(0, 1, 0, 0, 1, 0, 4) > 0.99);
        assertTrue(SmokeGeometry.occupancy(0, 1, 0, 0, 1, 0, 4)
                > SmokeGeometry.occupancy(2, 1, 0, 0, 1, 0, 4));
        assertTrue(SmokeGeometry.occupancy(5, 1, 0, 0, 1, 0, 4) == 0.0);
    }
}
