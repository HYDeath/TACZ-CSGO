package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryLeasePolicyTest {

    @Test
    void firstZoneCaptures() {
        assertTrue(InventoryLeasePolicy.shouldCapture(false, false));
    }

    @Test
    void secondZoneDoesNotRecaptureEmptyKit() {
        assertFalse(InventoryLeasePolicy.shouldCapture(true, false));
        assertFalse(InventoryLeasePolicy.shouldCapture(false, true));
    }

    @Test
    void ownerRestoresOnlyAfterLeavingEveryZone() {
        assertTrue(InventoryLeasePolicy.shouldRestore(true, false));
        assertFalse(InventoryLeasePolicy.shouldRestore(true, true));
        assertFalse(InventoryLeasePolicy.shouldRestore(false, false));
    }
}
