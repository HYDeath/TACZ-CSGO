package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.storage.InventorySnapshotStore;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminInventoryBackupPolicyTest {

    @Test
    void refusesInMatchBeforeOtherZones() {
        assertEquals(AdminInventoryBackupPolicy.Refuse.IN_CSGO,
                AdminInventoryBackupPolicy.refuseRestore(true, true));
        assertEquals(AdminInventoryBackupPolicy.Refuse.OTHER_ZONE,
                AdminInventoryBackupPolicy.refuseRestore(false, true));
        assertEquals(AdminInventoryBackupPolicy.Refuse.NONE,
                AdminInventoryBackupPolicy.refuseRestore(false, false));
    }

    @Test
    void blankSlotMeansNewestBackup() {
        assertEquals(1, AdminInventoryBackupPolicy.parseSlot(null).orElse(-1));
        assertEquals(1, AdminInventoryBackupPolicy.parseSlot("").orElse(-1));
        assertEquals(2, AdminInventoryBackupPolicy.parseSlot("2").orElse(-1));
    }

    @Test
    void rejectsSlotsOutsideHistoryWindow() {
        assertTrue(AdminInventoryBackupPolicy.parseSlot("0").isEmpty());
        assertEquals(4, AdminInventoryBackupPolicy.parseSlot("4").orElse(-1));
        assertEquals(10, AdminInventoryBackupPolicy.parseSlot("10").orElse(-1));
        assertTrue(AdminInventoryBackupPolicy.parseSlot("11").isEmpty());
        assertTrue(AdminInventoryBackupPolicy.parseSlot("x").isEmpty());
        assertFalse(AdminInventoryBackupPolicy.slotAvailable(1, 0));
        assertTrue(AdminInventoryBackupPolicy.slotAvailable(1, 1));
        assertFalse(AdminInventoryBackupPolicy.slotAvailable(2, 1));
        assertEquals(InventorySnapshotStore.MAX_HISTORY, AdminInventoryBackupPolicy.MAX_SLOTS);
    }
}
