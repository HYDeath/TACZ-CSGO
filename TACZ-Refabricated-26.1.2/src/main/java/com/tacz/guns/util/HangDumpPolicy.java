package com.tacz.guns.util;

/**
 * 卡死转储限频：最多 5 份，相邻两份至少间隔 60 秒。逻辑与线程、文件无关，方便单测。
 */
public final class HangDumpPolicy {
    public static final int MAX_DUMPS = 5;
    public static final long MIN_INTERVAL_MS = 60_000L;

    private HangDumpPolicy() {
    }

    public static boolean shouldDump(int dumpsSoFar, long nowMs, long lastDumpMs) {
        if (dumpsSoFar >= MAX_DUMPS) {
            return false;
        }
        return lastDumpMs == 0L || nowMs - lastDumpMs >= MIN_INTERVAL_MS;
    }
}
