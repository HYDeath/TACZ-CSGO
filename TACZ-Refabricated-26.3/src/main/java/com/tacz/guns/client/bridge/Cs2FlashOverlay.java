package com.tacz.guns.client.bridge;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** CS2 two-phase overlay: hold at maxAlpha, then linear fade to 0. */
@Environment(EnvType.CLIENT)
public final class Cs2FlashOverlay {
    private static volatile long startNs;
    private static volatile long holdNs;
    private static volatile long fadeNs;
    private static volatile float maxAlpha;

    /** Of the players one watches; {@code start} is a nanoTime. */
    private record Seen(long start, long hold, long fade, float peak) {}

    private static final Map<UUID, Seen> SEEN = new ConcurrentHashMap<>();

    private Cs2FlashOverlay() {}

    /** Somebody one may watch has been blinded; a longer flash stays. */
    public static void seen(UUID player, float hold, float fade, float peak) {
        long now = System.nanoTime();
        SEEN.values().removeIf(old -> now - old.start() >= old.hold() + old.fade());
        SEEN.merge(player, new Seen(now, (long) (hold * 1.0e9), (long) (fade * 1.0e9), peak),
                (old, next) -> old.start() + old.hold() + old.fade() - now >= next.hold() + next.fade() ? old : next);
    }

    static float watchedAlpha(UUID player, long now) {
        Seen seen = SEEN.get(player);
        return seen == null ? 0.0f : alpha(now - seen.start(), seen.hold(), seen.fade(), seen.peak());
    }

    /** What is on the screen now: the own flash, or that of the player one looks through. */
    private static float shown(long now) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isSpectator()) return currentAlpha(now);
        return mc.getCameraEntity() instanceof Player watched && watched != mc.player && mc.options.getCameraType().isFirstPerson()
                ? watchedAlpha(watched.getUUID(), now) : 0.0f;
    }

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

    /** With the server. */
    public static void forget() {
        clear();
        SEEN.clear();
    }

    public static void render(GuiGraphicsExtractor g, float partialTick) {
        long now = System.nanoTime();
        Minecraft mc = Minecraft.getInstance();
        if (startNs != 0L && (mc.player == null || mc.player.isSpectator() || mc.player.getHealth() <= 0.0f)) {
            clear();
            Cs2FlashDeafen.clear();
        }
        if (startNs != 0L && now >= startNs + holdNs + fadeNs) clear();
        float alpha = shown(now);
        if (alpha < 1.0f / 255.0f) return;
        int color = Math.round(alpha * 255.0f) << 24 | 0x00FFFFFF;
        g.fill(0, 0, g.guiWidth(), g.guiHeight(), color);
    }

    public static boolean blocking() {
        return shown(System.nanoTime()) >= 0.20f;
    }

    private static long remainingNs(long now) {
        long start = startNs;
        if (start == 0L) return 0L;
        long end = start + holdNs + fadeNs;
        return Math.max(0L, end - now);
    }

    static float currentAlpha(long nowNs) {
        long start = startNs;
        return start == 0L ? 0.0f : alpha(nowNs - start, holdNs, fadeNs, maxAlpha);
    }

    private static float alpha(long elapsed, long hold, long fade, float peak) {
        if (elapsed <= hold) return peak;
        if (fade <= 0L || elapsed >= hold + fade) return 0.0f;
        double progress = 1.0 - (elapsed - hold) / (double) fade;
        return (float) (peak * progress);
    }
}
