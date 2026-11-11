package com.tacz.guns.client.util;

import com.tacz.guns.GunMod;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class TaczClientDiagnostics {
    private static final boolean ENABLED = Boolean.getBoolean("tacz.clientDiagnostics");
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();
    private static final ConcurrentHashMap<String, Long> LAST_LOG = new ConcurrentHashMap<>();

    private TaczClientDiagnostics() {
    }

    public static boolean isEnabled() {
        return ENABLED;
    }

    public static void infoOnce(String category, String key, String message, Object... args) {
        if (ENABLED && SEEN.add(category + ":info:" + key)) {
            GunMod.LOGGER.info("[TACZ-DIAG][{}] " + message, withCategory(category, args));
        }
    }

    public static void warnOnce(String category, String key, String message, Object... args) {
        if (ENABLED && SEEN.add(category + ":warn:" + key)) {
            GunMod.LOGGER.warn("[TACZ-DIAG][{}] " + message, withCategory(category, args));
        }
    }

    public static void infoEvery(String category, String key, long intervalMs, String message, Object... args) {
        if (shouldLog(category, key, intervalMs)) {
            GunMod.LOGGER.info("[TACZ-DIAG][{}] " + message, withCategory(category, args));
        }
    }

    public static void warnEvery(String category, String key, long intervalMs, String message, Object... args) {
        if (shouldLog(category, key, intervalMs)) {
            GunMod.LOGGER.warn("[TACZ-DIAG][{}] " + message, withCategory(category, args));
        }
    }

    private static boolean shouldLog(String category, String key, long intervalMs) {
        if (!ENABLED) return false;
        long now = System.currentTimeMillis();
        String fullKey = category + ":" + key;
        Long previous = LAST_LOG.get(fullKey);
        if (previous != null && now - previous < intervalMs) {
            return false;
        }
        LAST_LOG.put(fullKey, now);
        return true;
    }

    private static Object[] withCategory(String category, Object[] args) {
        Object[] out = new Object[args.length + 1];
        out[0] = category;
        System.arraycopy(args, 0, out, 1, args.length);
        return out;
    }
}
