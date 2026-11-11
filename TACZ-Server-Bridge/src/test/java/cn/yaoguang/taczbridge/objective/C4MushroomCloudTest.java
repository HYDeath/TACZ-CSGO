package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4MushroomCloudTest {

    @Test
    void cloudStallsAtCs2HeightAndTheCapIsWiderThanTheStem() {
        assertEquals(28.0, C4MushroomCloud.height(32), 1e-9);
        assertEquals(28.0, C4MushroomCloud.height(56), 1e-9);
        assertEquals(0.0, C4MushroomCloud.topRadius(9), 1e-9);
        assertEquals(14.0, C4MushroomCloud.topRadius(34), 1e-9);
        assertTrue(C4MushroomCloud.topRadius(34) > C4MushroomCloud.stemRadius() * 3.0);
        assertEquals(18.0, C4MushroomCloud.shockwaveMaxRadius(), 1e-9);
        assertEquals(14, C4MushroomCloud.stemLayers());
        assertEquals(8, C4MushroomCloud.capRings());
        assertFalse(C4MushroomCloud.capVisible(9));
        assertTrue(C4MushroomCloud.capVisible(10));
    }
}
