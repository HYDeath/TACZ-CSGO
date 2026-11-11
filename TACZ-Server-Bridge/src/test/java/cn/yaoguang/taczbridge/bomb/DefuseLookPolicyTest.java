package cn.yaoguang.taczbridge.bomb;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefuseLookPolicyTest {

    @Test
    void facingTheBombKeepsDefuseAndTurningPast90Cancels() {
        // Bukkit yaw 0 looks +Z; yaw 180 looks -Z.
        assertFalse(DefuseLookMath.lookingAway(0, 64, 0, 0, 0, 1, 0, 64, 4, 90));
        assertTrue(DefuseLookMath.lookingAway(0, 64, 0, 0, 0, -1, 0, 64, 4, 90));
    }
}
