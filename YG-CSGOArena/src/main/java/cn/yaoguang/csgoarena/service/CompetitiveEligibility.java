package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.MarketTaxPort;

/** Only {@link MarketTaxPort.Eligibility#DENIED} blocks join/start (alt farm). */
public final class CompetitiveEligibility {
    private CompetitiveEligibility() {}

    public static boolean blocks(MarketTaxPort.Eligibility eligibility) {
        return eligibility == MarketTaxPort.Eligibility.DENIED;
    }
}
