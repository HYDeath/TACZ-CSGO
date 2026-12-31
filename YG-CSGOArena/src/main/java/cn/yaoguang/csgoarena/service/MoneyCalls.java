package cn.yaoguang.csgoarena.service;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/** Questions to an economy that belongs to somebody else. */
final class MoneyCalls {
    private MoneyCalls() {}

    /** An economy that throws at once, or was exchanged while the server runs, has failed like one that says so later. */
    static <T> CompletableFuture<T> ask(Supplier<CompletionStage<T>> question) {
        try {
            CompletionStage<T> answer = question.get();
            return answer != null ? answer.toCompletableFuture() : CompletableFuture.failedFuture(new IllegalStateException("no answer"));
        } catch (RuntimeException | LinkageError error) {
            return CompletableFuture.failedFuture(error);
        }
    }
}
