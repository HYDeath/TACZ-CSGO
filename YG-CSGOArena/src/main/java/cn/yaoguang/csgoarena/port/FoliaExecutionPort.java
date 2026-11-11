package cn.yaoguang.csgoarena.port;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

public interface FoliaExecutionPort {
    CompletionStage<Void> global(Runnable task);
    CompletionStage<Void> entity(UUID entityId, Runnable task);
    CompletionStage<Void> region(String world, int chunkX, int chunkZ, Runnable task);
    Cancellable repeatGlobal(Duration initialDelay, Duration period, Supplier<Boolean> task);

    interface Cancellable { void cancel(); }
}
