package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.MarketTaxPort;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitiveEligibilityTest {

    @Test
    void onlyDeniedBlocks() {
        assertTrue(CompetitiveEligibility.blocks(MarketTaxPort.Eligibility.DENIED));
        assertFalse(CompetitiveEligibility.blocks(MarketTaxPort.Eligibility.ALLOWED));
        assertFalse(CompetitiveEligibility.blocks(MarketTaxPort.Eligibility.SERVICE_UNAVAILABLE));
        assertFalse(CompetitiveEligibility.blocks(MarketTaxPort.Eligibility.FAILED));
    }
}
