package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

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
}
