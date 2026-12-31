package cn.yaoguang.taczbridge.cs2data;

import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy.Motion;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class Cs2AccuracyTest {
    private static final double NEVER = Double.POSITIVE_INFINITY;

    /** The shipped weapon files, so a wrong number there fails here. */
    private static Cs2WeaponDefinition weapon(String id) throws Exception {
        Path file = Path.of("..", "cs2-weapon-schema-v3", "weapons", id + ".json");
        return Cs2WeaponParser.parse(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
    }

    private static double shot(Cs2WeaponDefinition weapon, boolean secondary, Motion motion) {
        return Cs2Accuracy.inaccuracy(weapon, secondary, motion, 0.0) + weapon.spread(secondary);
    }

    @Test
    void ak47MatchesTheCs2Table() throws Exception {
        Cs2WeaponDefinition ak = weapon("ak_47");
        assertEquals(7.01, shot(ak, false, Motion.still(false)), 1e-6);
        assertEquals(5.41, shot(ak, false, Motion.still(true)), 1e-6);
        assertEquals(182.07, shot(ak, false, Motion.ground(false, false, 1.0)), 1e-6);
        assertEquals(0.40, Cs2Accuracy.toEngineDegrees(7.01), 0.01);
        assertEquals(10.3, Cs2Accuracy.toEngineDegrees(182.07), 0.1);
    }

    @Test
    void onlyTheDesertEagleIsInaccurateAtTheTopOfAJump() throws Exception {
        Cs2WeaponDefinition deagle = weapon("desert_eagle");
        assertEquals(331.55, Cs2Accuracy.airPenalty(deagle.jumpInitial, deagle.jumpApex, 0.0), 1e-6);
        assertEquals(548.82, Cs2Accuracy.airPenalty(deagle.jumpInitial, deagle.jumpApex, Cs2Accuracy.JUMP_SPEED_CS), 1e-6);
        assertEquals(0.0, Cs2Accuracy.airPenalty(weapon("glock_18").jumpInitial, weapon("glock_18").jumpApex, 0.0));
    }

    @Test
    void slowMovementIsAccurateAndWalkingIsBetterThanRunning() throws Exception {
        Cs2WeaponDefinition ak = weapon("ak_47");
        assertEquals(7.01, shot(ak, false, Motion.ground(false, false, 0.34)), 1e-6);
        double walk = shot(ak, false, Motion.ground(false, true, 0.52));
        double sameSpeedRunning = shot(ak, false, Motion.ground(false, false, 0.52));
        assertEquals(7.01 + 175.06 * (0.18 / 0.61), walk, 0.01);
        assertTrue(walk < sameSpeedRunning && sameSpeedRunning < 182.07);
    }

    @Test
    void onlyTheScopeMakesTheAwpAccurate() throws Exception {
        Cs2WeaponDefinition awp = weapon("awp");
        assertEquals(81.0, shot(awp, false, Motion.still(false)), 1e-6);
        assertEquals(2.2, shot(awp, true, Motion.still(false)), 1e-6);
        assertTrue(shot(awp, true, Motion.ground(false, false, 1.0)) > 170.0);
    }

    @Test
    void jumpingIsWorstAtTheStartAndTheScoutHitsAtTheTop() throws Exception {
        Cs2WeaponDefinition scout = weapon("ssg_08");
        Motion start = new Motion(false, false, false, 0.0, true, Cs2Accuracy.JUMP_SPEED_CS, 0.0, NEVER, 0.0);
        Motion top = new Motion(false, false, false, 0.0, true, 0.0, 0.4, NEVER, 0.0);
        assertEquals(3.23 + 208.72 + 5.72, shot(scout, true, start), 0.01);
        assertEquals(3.23, shot(scout, true, top), 0.02);
        Cs2WeaponDefinition ak = weapon("ak_47");
        assertTrue(shot(ak, false, top) > 7.01 + 5.0, "the AK still carries its jump");
    }

    @Test
    void aHardLandingWearsOffWithinTheRecoveryTime() throws Exception {
        Cs2WeaponDefinition ak = weapon("ak_47");
        Motion landed = new Motion(false, false, false, 0.0, false, 0.0, NEVER, 0.0, Cs2Accuracy.JUMP_SPEED_CS);
        Motion later = new Motion(false, false, false, 0.0, false, 0.0, NEVER, 0.368, Cs2Accuracy.JUMP_SPEED_CS);
        assertEquals(80.09, shot(ak, false, landed), 0.05);
        assertEquals(7.01 + 7.308, shot(ak, false, later), 0.05);
    }

    @Test
    void penaltiesFallToATenthAfterTheRecoveryTime() throws Exception {
        assertEquals(1.0, Cs2Accuracy.decay(10.0, 0.4, 0.4), 1e-9);
        assertEquals(0.0, Cs2Accuracy.decay(10.0, NEVER, 0.4));
        Cs2WeaponDefinition ak = weapon("ak_47");
        assertEquals(0.368, ak.recoverySeconds(false, 1), 1e-9);
        assertEquals(0.506, ak.recoverySeconds(false, 5), 1e-9);
        assertEquals(0.305257, ak.recoverySeconds(true, 0), 1e-9);
    }

    @Test
    void weaponFilesCarryTheCs2Ammunition() throws Exception {
        assertEquals(10, weapon("awp").reserveAmmo);
        assertEquals(90, weapon("ak_47").reserveAmmo);
        assertEquals(60, weapon("m4a1_s").reserveAmmo);
        assertEquals(32, weapon("nova").reserveAmmo);
        assertTrue(weapon("ak_47").discardMagazine);
        assertFalse(weapon("nova").discardMagazine);
        assertFalse(weapon("glock_18").automatic);
        assertEquals(0.4, weapon("ak_47").flinchLarge, 1e-9);
    }
}
