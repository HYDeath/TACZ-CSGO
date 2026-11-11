package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlantLockPolicyTest {

    @Test
    void rootsOnlyAtSiteWithC4WhileHoldingAttack() {
        assertTrue(PlantLockPolicy.shouldRoot(true, true, true));
        assertFalse(PlantLockPolicy.shouldRoot(false, true, true));
        assertFalse(PlantLockPolicy.shouldRoot(true, false, true));
        assertFalse(PlantLockPolicy.shouldRoot(true, true, false));
    }

    @Test
    void smallStepsDoNotCancelPlant() {
        assertFalse(PlantLockPolicy.movementCancelsPlant(0.0));
        assertFalse(PlantLockPolicy.movementCancelsPlant(0.09));
        assertFalse(PlantLockPolicy.movementCancelsPlant(4.0));
        assertTrue(PlantLockPolicy.movementCancelsPlant(16.01));
        assertTrue(PlantLockPolicy.movementCancelsPlant(Double.NaN));
    }
}
