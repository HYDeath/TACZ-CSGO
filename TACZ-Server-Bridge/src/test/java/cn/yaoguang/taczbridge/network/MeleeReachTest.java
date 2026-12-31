package cn.yaoguang.taczbridge.network;

import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeleeReachTest {
    private static final BoundingBox BODY = new BoundingBox(0.0, 0.0, 0.0, 0.6, 1.8, 0.6);

    /** Somebody leans on the far side of a door: the box the blade hits sticks out in front of it. */
    @Test
    void theWayGoesUpToTheBodyAndNotOnlyToTheWiderBox() {
        Vector inFront = new Vector(0.3, 1.5, -0.4);
        Vector body = TaczShootHandler.nearestIn(BODY, inFront);
        assertTrue(body.getZ() > 0.0, "a door between -0.19 and 0 is in the way: " + body);
        assertEquals(0.3, body.getX(), 1.0e-9);
        assertEquals(1.5, body.getY(), 1.0e-9);
    }

    @Test
    void aPointInsideStaysWhereItIs() {
        assertEquals(new Vector(0.2, 1.0, 0.4), TaczShootHandler.nearestIn(BODY, new Vector(0.2, 1.0, 0.4)));
    }
}
