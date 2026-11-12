package com.tacz.guns.util;

import com.tacz.guns.GunMod;

/**
 * 常驻的轻量阶段计时。只在耗时达到阈值，或调用方显式要求时写一行 {@code [TACZ-PERF]}。
 */
public final class TaczPerf {
    private static final long LOG_THRESHOLD_MS = 20L;

    private TaczPerf() {
    }

    public static long start() {
        return System.nanoTime();
    }

    public static void end(String phase, long startNs) {
        long ms = (System.nanoTime() - startNs) / 1_000_000L;
        if (ms >= LOG_THRESHOLD_MS) {
            GunMod.LOGGER.info("[TACZ-PERF] {} {} ms", phase, ms);
        }
    }

    public static void log(String message) {
        GunMod.LOGGER.info("[TACZ-PERF] {}", message);
    }

    public static void startup() {
        Runtime runtime = Runtime.getRuntime();
        log("maxHeap=" + (runtime.maxMemory() / (1024 * 1024)) + "MB processors=" + runtime.availableProcessors());
    }
}
