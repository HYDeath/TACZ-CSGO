package cn.yaoguang.csgoarena.port;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

public interface InventoryPort {
    enum Stage {
        CAPTURED,
        EQUIPPED,
        ARRIVED,
        RESTORE_PENDING,
        INVENTORY_RESTORED,
        RETURNED
    }

    record Result(String operationId, UUID roomId, String matchId, UUID playerId,
                  Stage stage, boolean changed) {
        public Result {
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(roomId, "roomId");
            Objects.requireNonNull(matchId, "matchId");
            Objects.requireNonNull(playerId, "playerId");
            Objects.requireNonNull(stage, "stage");
        }
    }

    CompletionStage<Result> captureAndEnter(String operationId, UUID roomId,
                                            String matchId, long matchRevision, UUID playerId);
    CompletionStage<Result> restoreAndExit(String operationId, UUID roomId,
                                           String matchId, UUID playerId);
}
