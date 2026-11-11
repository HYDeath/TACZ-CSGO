package cn.yaoguang.csgoarena.service;

import java.math.BigDecimal;
import java.util.UUID;

public interface MarketTaxService {
    Decision authorizeCreate(UUID actor, String operationId, BigDecimal amount);
    Decision authorizeJoin(UUID actor, UUID roomId, String operationId, BigDecimal amount);
    Decision authorizeStart(UUID actor, UUID roomId, String operationId);

    record Decision(boolean allowed, String code, String message) {
        public static Decision unavailable() { return new Decision(false, "SERVICE_UNAVAILABLE", "market tax service unavailable"); }
    }
}
