package com.tacz.guns.csgo.client;

/**
 * In a CSGO match, switching onto a throwable must be throwable immediately.
 * Survival keeps the LR pack cooldown so nade spam stays gated there.
 */
public final class CsgoThrowSwitchPolicy {
    public static final long MATCH_CLICK_DEBOUNCE_MS = 100L;

    private CsgoThrowSwitchPolicy() {
    }

    public static boolean switchedThrowable(String previousId, int previousSlot, String id, int slot) {
        if (id == null || id.isBlank()) return false;
        return previousSlot != slot || !id.equals(previousId);
    }

    public static long clickDelayMs(boolean matchActive, int cooldownTicks) {
        if (matchActive) return MATCH_CLICK_DEBOUNCE_MS;
        return Math.max(MATCH_CLICK_DEBOUNCE_MS, Math.max(0, cooldownTicks) * 50L);
    }
}
