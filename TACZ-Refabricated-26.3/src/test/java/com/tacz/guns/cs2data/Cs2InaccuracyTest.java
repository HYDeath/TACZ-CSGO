package com.tacz.guns.cs2data;

import com.google.gson.JsonParser;
import com.tacz.guns.cs2data.Cs2Inaccuracy.Motion;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The same numbers as in the server's Cs2AccuracyTest. */
class Cs2InaccuracyTest {
    private static final double NEVER = Double.POSITIVE_INFINITY;

    private static Cs2Inaccuracy gun(String id) throws Exception {
        return Cs2WeaponParser.parse(JsonParser.parseString(Files.readString(Path.of("..", "cs2-weapon-schema-v3", "weapons", id + ".json"))).getAsJsonObject()).inaccuracy;
    }

    private static Motion ground(boolean crouching, boolean walking, double speed) { return new Motion(crouching, walking, false, speed, false, 0.0, NEVER, NEVER, 0.0); }

    @Test
    void onTheGround() throws Exception {
        Cs2Inaccuracy ak = gun("ak_47");
        assertEquals(7.01, ak.at(false, Motion.STILL, 0.0), 1.0e-6);
        assertEquals(5.41, ak.at(false, ground(true, false, 0.0), 0.0), 1.0e-6);
        assertEquals(182.07, ak.at(false, ground(false, false, 1.0), 0.0), 1.0e-6);
        assertEquals(7.01, ak.at(false, ground(false, false, 0.34), 0.0), 1.0e-6);
        assertEquals(7.01 + 175.06 * (0.18 / 0.61), ak.at(false, ground(false, true, 0.52), 0.0), 0.01);
        assertEquals(2.2, gun("awp").at(true, Motion.STILL, 0.0), 1.0e-6);
        assertEquals(81.0, gun("awp").at(false, Motion.STILL, 0.0), 1.0e-6);
    }

    @Test
    void inTheAirAndAfterALanding() throws Exception {
        Cs2Inaccuracy ak = gun("ak_47");
        double jump = ak.at(false, new Motion(false, false, false, 0.0, true, 301.99338, 0.0, NEVER, 0.0), 0.0);
        assertEquals(7.01 + 100.94 + 147.77 - 7.01, jump, 1.0e-6);
        assertTrue(ak.at(false, new Motion(false, false, false, 0.0, true, 0.0, 0.4, NEVER, 0.0), 0.0) < jump);
        Motion landed = new Motion(false, false, false, 0.0, false, 0.0, NEVER, 0.0, 301.99338);
        assertEquals(80.092398, ak.at(false, landed, 0.0), 1.0e-6);
    }

    @Test
    void theShotsBefore() throws Exception {
        Cs2Inaccuracy ak = gun("ak_47");
        assertEquals(7.8, ak.fire(false));
        assertEquals(0.368, ak.recovery(false, 1), 1.0e-9);
        assertEquals(0.506, ak.recovery(false, 9), 1.0e-9);
        assertEquals(0.78, Cs2Inaccuracy.decay(7.8, 0.368, 0.368), 1.0e-9);
    }
}
