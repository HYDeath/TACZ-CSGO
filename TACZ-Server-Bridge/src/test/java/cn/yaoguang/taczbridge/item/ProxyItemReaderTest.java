package cn.yaoguang.taczbridge.item;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProxyItemReaderTest {
    @Test
    void canonicalC4AcceptsLegacyId() {
        assertEquals(ProxyItemReader.C4_ID, ProxyItemReader.canonicalThrowableId("lrtactical:c4"));
        assertEquals(ProxyItemReader.C4_ID, ProxyItemReader.canonicalThrowableId("lrtactical:test_c4"));
        assertNull(ProxyItemReader.canonicalThrowableId(""));
        assertNull(ProxyItemReader.canonicalThrowableId(null));
    }

    @Test
    void destroyC4KeepsItsOwnIdentityInsteadOfCollapsingIntoPlainC4() {
        assertEquals(ProxyItemReader.C4_DESTROY_ID, ProxyItemReader.canonicalThrowableId("lrtactical:c4_destroy"));
        assertEquals(ProxyItemReader.C4_DESTROY_ID, ProxyItemReader.canonicalThrowableId(" LRTactical:C4_Destroy "));
        assertEquals("lrtactical:c4_destroy", ProxyItemReader.C4_DESTROY_ID);
    }
}
