package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4PlantPlacementTest {

    @Test
    void solidTopWithinTwoBlocksSitsOnTheSurface() {
        C4PlantPlacement.Result placed = C4PlantPlacement.resolve(10.3, 66.2, -4.1, 65.0);
        assertTrue(placed.grounded());
        assertEquals(10.3, placed.x(), 1e-9);
        assertEquals(65.0 + C4PlantPlacement.SURFACE_LIFT, placed.y(), 1e-9);
        assertEquals(-4.1, placed.z(), 1e-9);
    }

    @Test
    void noSupportUsesFootHover() {
        C4PlantPlacement.Result placed = C4PlantPlacement.resolve(3.0, 80.0, 5.0, Double.NaN);
        assertFalse(placed.grounded());
        assertEquals(80.0 + C4PlantPlacement.AIR_LIFT, placed.y(), 1e-9);
    }

    @Test
    void supportTooFarBelowStaysAirborne() {
        C4PlantPlacement.Result placed = C4PlantPlacement.resolve(0, 70.0, 0, 66.0);
        assertFalse(placed.grounded());
    }
}
