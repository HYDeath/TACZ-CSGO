package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpawnScatterTest {

    @Test
    void fivePlayersStayInsideRadiusAndApart() {
        var offsets = SpawnScatter.place(5);
        for (var offset : offsets) {
            double r = Math.hypot(offset.x(), offset.z());
            assertTrue(r <= SpawnScatter.RADIUS + 0.001, "offset outside 2-block radius: " + r);
        }
        for (int i = 0; i < offsets.size(); i++) {
            for (int j = i + 1; j < offsets.size(); j++) {
                double dx = offsets.get(i).x() - offsets.get(j).x();
                double dz = offsets.get(i).z() - offsets.get(j).z();
                assertTrue(Math.hypot(dx, dz) + 0.0001 >= SpawnScatter.MIN_SEPARATION);
            }
        }
    }

    /** A wall right beside the spawn: everybody stands on the free side of it, and on the spawn where nothing is free. */
    @Test
    void nobodyIsPutIntoAWall() {
        for (int run = 0; run < 200; run++) {
            for (SpawnScatter.Offset offset : SpawnScatter.place(5, at -> at.x() > -0.3)) assertTrue(offset.x() > -0.3, offset.toString());
            for (SpawnScatter.Offset offset : SpawnScatter.place(5, at -> false)) assertEquals(0.0, Math.hypot(offset.x(), offset.z()));
        }
    }
}
