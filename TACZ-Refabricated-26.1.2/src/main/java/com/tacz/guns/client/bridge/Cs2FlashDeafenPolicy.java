package com.tacz.guns.client.bridge;

/**
 * LR flash tinnitus math: duck every world sound to 1%, keep the ringing
 * itself at full volume. Fade the duck in the last two seconds.
 */
public final class Cs2FlashDeafenPolicy {
    public static final float MIN_VOLUME_FACTOR = 0.01f;
    public static final float FADE_START_TICKS = 40.0f;
    private static final float NANOS_PER_TICK = 50_000_000.0f;

    private Cs2FlashDeafenPolicy() {
    }

    public static boolean worldSource(String source) {
        if (source == null) {
            return false;
        }
        String name = source.toLowerCase();
        return !"master".equals(name) && !"music".equals(name) && !"ui".equals(name);
    }

    public static float volumeFactor(boolean ringingSound, boolean worldAudio, long remainingNs) {
        if (ringingSound || !worldAudio || remainingNs <= 0L) {
            return 1.0f;
        }
        float remainingTicks = remainingNs / NANOS_PER_TICK;
        float progress = Math.min(remainingTicks / FADE_START_TICKS, 1.0f);
        return MIN_VOLUME_FACTOR + (1.0f - progress) * (1.0f - MIN_VOLUME_FACTOR);
    }

    public static float ringingVolume(long remainingNs) {
        if (remainingNs <= 0L) {
            return 0.0f;
        }
        float remainingTicks = remainingNs / NANOS_PER_TICK;
        return remainingTicks >= FADE_START_TICKS ? 1.0f : remainingTicks / FADE_START_TICKS;
    }
}
