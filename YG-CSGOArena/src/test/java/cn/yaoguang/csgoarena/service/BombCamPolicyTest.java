package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BombCamPolicyTest {

    @Test
    void onlyDefusalPlantedTWipeWithCtAlive() {
        assertTrue(BombCamPolicy.active(true, true, 0, 2));
        assertFalse(BombCamPolicy.active(true, true, 1, 2), "living T still watch teammates");
        assertFalse(BombCamPolicy.active(true, true, 0, 0), "no CT left");
        assertFalse(BombCamPolicy.active(true, false, 0, 2), "bomb not planted");
        assertFalse(BombCamPolicy.active(false, true, 0, 2), "TDM has no C4 cam");
    }

    @Test
    void cameraSitsWorldPlusXPlusY() {
        assertEquals(12.0, BombCamPolicy.cameraX(10.0));
        assertEquals(22.0, BombCamPolicy.cameraY(20.0));
        assertEquals(5.0, BombCamPolicy.cameraZ(5.0));
    }
}
