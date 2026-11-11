package cn.yaoguang.taczbridge.integration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestrictedItemAcquisitionGateTest {
    @Test
    void administratorOrArenaParticipantMayAcquireRestrictedItem() {
        assertFalse(RestrictedItemAcquisitionGate.permitsRestricted(false, false));
        assertTrue(RestrictedItemAcquisitionGate.permitsRestricted(true, false));
        assertTrue(RestrictedItemAcquisitionGate.permitsRestricted(false, true));
        assertTrue(RestrictedItemAcquisitionGate.permitsRestricted(true, true));
    }

    @Test
    void destroyC4NeedsItsOwnPermissionAndNeverFollowsTheArenaRule() {
        assertTrue(RestrictedItemAcquisitionGate.permitsDestroy(true));
        assertFalse(RestrictedItemAcquisitionGate.permitsDestroy(false));
    }
}
