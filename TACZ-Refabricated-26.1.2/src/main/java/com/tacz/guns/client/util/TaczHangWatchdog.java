package com.tacz.guns.client.util;

import com.tacz.guns.GunMod;
import com.tacz.guns.util.HangDumpPolicy;
import net.fabricmc.loader.api.FabricLoader;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 渲染线程心跳超过 8 秒没有更新时，把全部线程栈写到 {@code logs/tacz-hang-*.txt}。
 * {@code -Dtacz.hangWatchdog.disable=true} 可关闭。
 */
public final class TaczHangWatchdog {
    private static final long STALL_NS = 8_000_000_000L;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static volatile long beatNs = System.nanoTime();
    private static volatile boolean running;
    private static int dumps;
    private static long lastDumpMs;

    private TaczHangWatchdog() {
    }

    public static void start() {
        if (Boolean.getBoolean("tacz.hangWatchdog.disable") || running) {
            return;
        }
        running = true;
        beat();
        Thread thread = new Thread(TaczHangWatchdog::loop, "tacz-hang-watchdog");
        thread.setDaemon(true);
        thread.start();
    }

    public static void beat() {
        beatNs = System.nanoTime();
    }

    private static void loop() {
        while (running) {
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            long stalledNs = System.nanoTime() - beatNs;
            if (stalledNs < STALL_NS) {
                continue;
            }
            dump(stalledNs);
        }
    }

    private static void dump(long stalledNs) {
        long now = System.currentTimeMillis();
        if (!HangDumpPolicy.shouldDump(dumps, now, lastDumpMs)) {
            return;
        }
        dumps++;
        lastDumpMs = now;
        Path logs = FabricLoader.getInstance().getGameDir().resolve("logs");
        Path file = logs.resolve("tacz-hang-" + LocalDateTime.now().format(STAMP) + ".txt");
        StringBuilder report = new StringBuilder();
        report.append("render heartbeat stalled ").append(stalledNs / 1_000_000L).append(" ms\n");
        Runtime runtime = Runtime.getRuntime();
        report.append("heap used=").append((runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024))
                .append("MB max=").append(runtime.maxMemory() / (1024 * 1024)).append("MB\n");
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            report.append("gc ").append(bean.getName()).append(" count=").append(bean.getCollectionCount())
                    .append(" timeMs=").append(bean.getCollectionTime()).append('\n');
        }
        for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
            Thread thread = entry.getKey();
            report.append("\n\"").append(thread.getName()).append("\" ").append(thread.getState()).append('\n');
            for (StackTraceElement element : entry.getValue()) {
                report.append("    at ").append(element).append('\n');
            }
        }
        try {
            Files.createDirectories(logs);
            Files.writeString(file, report.toString(), StandardCharsets.UTF_8);
            GunMod.LOGGER.error("[TACZ-PERF] render thread stalled, wrote {}", file);
        } catch (Exception error) {
            GunMod.LOGGER.error("[TACZ-PERF] failed to write hang dump", error);
        }
    }
}
