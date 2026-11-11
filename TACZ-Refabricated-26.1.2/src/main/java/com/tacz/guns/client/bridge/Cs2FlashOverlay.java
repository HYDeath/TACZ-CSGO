package com.tacz.guns.client.bridge;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** CS2 two-phase overlay: hold at maxAlpha, then linear fade to 0. */
@Environment(EnvType.CLIENT)
public final class Cs2FlashOverlay {
    private static volatile long startNs;
    private static volatile long holdNs;
    private static volatile long fadeNs;
    private static volatile float maxAlpha;

    private Cs2FlashOverlay() {}

    public static void apply(float holdSeconds, float fadeSeconds, float alpha) {
        Minecraft.getInstance().execute(() -> {
            if (!Float.isFinite(holdSeconds) || !Float.isFinite(fadeSeconds) || !Float.isFinite(alpha)) return;
            float hold = Math.max(0.0f, holdSeconds);
            float fade = Math.max(0.0f, fadeSeconds);
            float peak = Math.max(0.0f, Math.min(1.0f, alpha));
            if (peak < 1.0f / 255.0f || (hold <= 0.0f && fade < 0.05f)) return;
            long now = System.nanoTime();
            long newHold = (long) (hold * 1_000_000_000L);
            long newFade = (long) (fade * 1_000_000_000L);
            long remaining = remainingNs(now);
            if (newHold + newFade <= remaining) return;
            startNs = now;
            holdNs = newHold;
            fadeNs = newFade;
            maxAlpha = peak;
        });
    }

    public static void clear() {
        startNs = 0L;
        holdNs = 0L;
        fadeNs = 0L;
        maxAlpha = 0.0f;
    }

    public static void render(GuiGraphicsExtractor g, float partialTick) {
        long now = System.nanoTime();
        float alpha = currentAlpha(now);
        if (alpha < 1.0f / 255.0f) {
            if (startNs != 0L && now >= startNs + holdNs + fadeNs) clear();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || mc.player.getHealth() <= 0.0f) {
            clear();
            Cs2FlashDeafen.clear();
            return;
        }
        int color = Math.round(alpha * 255.0f) << 24 | 0x00FFFFFF;
        g.fill(0, 0, g.guiWidth(), g.guiHeight(), color);
    }

    public static boolean blocking() {
        return currentAlpha(System.nanoTime()) >= 0.20f;
    }

    private static long remainingNs(long now) {
        long start = startNs;
        if (start == 0L) return 0L;
        long end = start + holdNs + fadeNs;
        return Math.max(0L, end - now);
    }

    static float currentAlpha(long nowNs) {
        long start = startNs;
        if (start == 0L) return 0.0f;
        long elapsed = nowNs - start;
        long hold = holdNs;
        long fade = fadeNs;
        float peak = maxAlpha;
        if (elapsed <= hold) return peak;
        if (fade <= 0L || elapsed >= hold + fade) return 0.0f;
        double progress = 1.0 - (elapsed - hold) / (double) fade;
        return (float) (peak * progress);
    }
}
