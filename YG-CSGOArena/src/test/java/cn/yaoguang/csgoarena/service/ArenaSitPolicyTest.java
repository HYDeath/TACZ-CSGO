package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaSitPolicyTest {

    @Test
    void matchAndMapBlockSitIncludingAdmins() {
        assertTrue(ArenaSitPolicy.blocked(false, true, false));
        assertTrue(ArenaSitPolicy.blocked(false, false, true));
        assertTrue(ArenaSitPolicy.blocked(false, true, true));
        assertFalse(ArenaSitPolicy.blocked(false, false, false));
        assertTrue(ArenaSitPolicy.blocked(true, true, true));
    }
}
