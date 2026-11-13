package cn.yaoguang.markettax.api;

import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** Compile-only stand-in, see compat-stubs/README.md. */
public interface PlayerStakeApi {
    enum Outcome { HELD, ALREADY_HELD, PAID, ALREADY_PAID, REFUNDED, ALREADY_REFUNDED, NOT_FOUND, REJECTED }

    record Result(Outcome outcome, String message) {}

    CompletionStage<Result> freeze(String requestId, String stakeId, String operationId, UUID player,
                                   long amount, String description);

    CompletionStage<Result> refund(String requestId, String stakeId, String operationId, String description);

    CompletionStage<Result> settlePayout(String requestId, String operationId, UUID recipient,
                                         long amount, String description);
}
