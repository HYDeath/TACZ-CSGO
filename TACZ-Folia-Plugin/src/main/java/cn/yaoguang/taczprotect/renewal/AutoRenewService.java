package cn.yaoguang.taczprotect.renewal;

import cn.yaoguang.taczprotect.payment.PaymentService;
import cn.yaoguang.taczprotect.scheduler.FoliaScheduler;
import cn.yaoguang.taczprotect.storage.StorageBackend;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

public final class AutoRenewService implements AutoCloseable {
    private final StorageBackend storage;
    private final PaymentService payments;
    private final FoliaScheduler scheduler;
    private final Clock clock;
    private final Duration window;
    private final Duration interval;
    private final Logger logger;
    private final AtomicBoolean running = new AtomicBoolean();
    private FoliaScheduler.TaskHandle handle;

    public AutoRenewService(StorageBackend storage, PaymentService payments, FoliaScheduler scheduler,
                            Clock clock, Duration window, Duration interval, Logger logger) {
        this.storage = storage; this.payments = payments; this.scheduler = scheduler; this.clock = clock;
        this.window = window; this.interval = interval; this.logger = logger;
    }

    public void start() {
        handle = scheduler.repeatAsync(Duration.ofSeconds(5), interval, ignored -> runOnce());
    }

    public void runOnce() {
        if (!running.compareAndSet(false, true)) return;
        try {
            var deadline = clock.instant().plus(window);
            for (var record : storage.findAutoRenewDue(deadline)) {
                try {
                    // The due list may be stale by now (manual renew, pause, auto-renew off).
                    var current = storage.find(record.playerId()).orElse(null);
                    if (current == null || current.paused() || !current.activeUntil().equals(record.activeUntil())
                            || !storage.isAutoRenew(record.playerId())) continue;
                    String key = PaymentService.renewalOperationKey(record.playerId(), record.activeUntil());
                    var result = payments.purchase(record.playerId(), key, "AUTO_RENEW");
                    if (!result.success()) logger.warning("Auto-renew failed for " + record.playerId() + ": " + result.message());
                } catch (RuntimeException error) {
                    logger.warning("Auto-renew crashed for " + record.playerId() + ": " + error);
                }
            }
        } finally { running.set(false); }
    }

    @Override public void close() { if (handle != null) handle.cancel(); }
}
