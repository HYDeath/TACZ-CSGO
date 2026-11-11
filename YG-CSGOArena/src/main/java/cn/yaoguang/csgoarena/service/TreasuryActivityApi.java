package cn.yaoguang.csgoarena.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface TreasuryActivityApi {
    void record(Activity activity);

    record Activity(
            String operationId,
            String activityType,
            UUID actor,
            UUID roomId,
            BigDecimal amount,
            Instant occurredAt
    ) {
        public Activity {
            if (operationId == null || operationId.isBlank()) throw new IllegalArgumentException("stable operationId is required");
        }
    }
}
