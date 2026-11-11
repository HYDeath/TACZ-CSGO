package cn.yaoguang.csgoarena.storage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryRestorePolicyTest {

    @Test
    void cmiSafeRestoreWritesModeFirstThenRestampAfterTeleport() {
        assertTrue(InventoryRestorePolicy.writeGameModeBeforeInventory());
        assertTrue(InventoryRestorePolicy.restampAfterTeleport());
        assertEquals(1L, InventoryRestorePolicy.delayedRestampTicks());
        assertEquals(5L, InventoryRestorePolicy.spectatorRestampTicks());
        assertTrue(InventoryRestorePolicy.skipRedundantGameMode("SURVIVAL", "SURVIVAL"));
        assertFalse(InventoryRestorePolicy.skipRedundantGameMode("ADVENTURE", "SURVIVAL"));
    }
}
