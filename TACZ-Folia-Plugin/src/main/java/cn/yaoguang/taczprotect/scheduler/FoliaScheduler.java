package cn.yaoguang.taczprotect.scheduler;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class FoliaScheduler {
    private final Plugin plugin;
    public FoliaScheduler(Plugin plugin) { this.plugin = plugin; }

    public CompletionStage<Void> entity(Entity entity, Runnable task) {
        var result = new CompletableFuture<Void>();
        boolean accepted = entity.getScheduler().execute(plugin, observed(task, result), () -> result.completeExceptionally(new IllegalStateException("entity scheduler retired")), 1L);
        if (!accepted) result.completeExceptionally(new IllegalStateException("entity scheduler rejected task"));
        return result;
    }
    public CompletionStage<Void> region(Location location, Runnable task) {
        var result = new CompletableFuture<Void>();
        plugin.getServer().getRegionScheduler().run(plugin, location, ignored -> observed(task, result).run()); return result;
    }
    public CompletionStage<Void> global(Runnable task) {
        var result = new CompletableFuture<Void>();
        plugin.getServer().getGlobalRegionScheduler().run(plugin, ignored -> observed(task, result).run()); return result;
    }
    public CompletionStage<Void> async(Runnable task) {
        var result = new CompletableFuture<Void>();
        plugin.getServer().getAsyncScheduler().runNow(plugin, ignored -> observed(task, result).run()); return result;
    }
    public CompletionStage<Void> asyncLater(Runnable task, Duration delay) {
        var result = new CompletableFuture<Void>();
        plugin.getServer().getAsyncScheduler().runDelayed(plugin, ignored -> observed(task, result).run(), delay.toMillis(), TimeUnit.MILLISECONDS); return result;
    }
    public TaskHandle repeatAsync(Duration initialDelay, Duration period, Consumer<ScheduledTask> task) {
        ScheduledTask scheduled = plugin.getServer().getAsyncScheduler().runAtFixedRate(plugin, task,
                initialDelay.toMillis(), period.toMillis(), TimeUnit.MILLISECONDS);
        return new TaskHandle(scheduled);
    }
    private static Runnable observed(Runnable task, CompletableFuture<Void> result) {
        return () -> { try { task.run(); result.complete(null); } catch (Throwable error) { result.completeExceptionally(error); } };
    }
    public record TaskHandle(ScheduledTask task) { public void cancel() { task.cancel(); } }
}
