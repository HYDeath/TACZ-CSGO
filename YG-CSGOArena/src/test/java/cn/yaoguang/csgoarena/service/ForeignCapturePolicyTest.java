package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.service.ForeignCapturePolicy.Decision;
import cn.yaoguang.csgoarena.service.ForeignCapturePolicy.ParkedPack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ForeignCapturePolicyTest {

    @Test
    void ownedWhenNoForeignSignals() {
        assertEquals(Decision.OWNED, ForeignCapturePolicy.decide(false, false, false, ParkedPack.ABSENT));
        assertEquals(Decision.OWNED, ForeignCapturePolicy.decide(false, false, false, ParkedPack.UNKNOWN));
    }

    @Test
    void stalePdcOnlyWhenConfirmedEmpty() {
        assertEquals(Decision.STALE_PDC, ForeignCapturePolicy.decide(false, true, false, ParkedPack.ABSENT));
        assertEquals(Decision.FOREIGN, ForeignCapturePolicy.decide(false, true, false, ParkedPack.UNKNOWN));
        assertEquals(Decision.FOREIGN, ForeignCapturePolicy.decide(false, true, false, ParkedPack.PRESENT));
    }

    @Test
    void inMemoryOrZoneAlwaysForeign() {
        assertEquals(Decision.FOREIGN, ForeignCapturePolicy.decide(true, true, false, ParkedPack.ABSENT));
        assertEquals(Decision.FOREIGN, ForeignCapturePolicy.decide(false, false, true, ParkedPack.ABSENT));
        assertEquals(Decision.FOREIGN, ForeignCapturePolicy.decide(true, false, false, ParkedPack.UNKNOWN));
    }

    @Test
    void foreignOwnerLabelPrefersMemoryThenPdc() {
        assertEquals("Duels", ForeignCapturePolicy.foreignOwnerLabel("Duels", "YG-BridgePractice", false));
        assertEquals("YG-BridgePractice", ForeignCapturePolicy.foreignOwnerLabel(null, "YG-BridgePractice", true));
        assertEquals("foreign-zone", ForeignCapturePolicy.foreignOwnerLabel(null, "", true));
        assertEquals("claim-denied", ForeignCapturePolicy.foreignOwnerLabel(null, null, false));
    }
}
