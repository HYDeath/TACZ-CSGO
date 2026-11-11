package com.tacz.guns.csgo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NekoVideo-style sliding RGB toast for lobby / shop actions.
 */
public final class CsgoToastOverlay {
    private static final Pattern RGB = Pattern.compile("^rgb:([0-9a-fA-F]{6}):([0-9a-fA-F]{6}):(.*)$");
    private static final long ENTER_NS = 300_000_000L;
    private static final long HOLD_NS = 2_400_000_000L;
    private static final long EXIT_NS = 280_000_000L;
    private static final int MAX_ACTIVE = 3;
    private static final int TOAST_H = 28;
    private static final int TOAST_GAP = 6;
    private static final Deque<Toast> QUEUE = new ArrayDeque<>();
    private static String lastPushed = "";

    private CsgoToastOverlay() {}

    public static synchronized void pushFromSnapshot(String raw) {
        if (raw == null || raw.isBlank()) {
            lastPushed = "";
            return;
        }
        Parsed parsed = parse(raw);
        if (parsed.text.isBlank() || parsed.text.equals(lastPushed)) return;
        lastPushed = parsed.text;
        while (QUEUE.size() >= MAX_ACTIVE) QUEUE.removeFirst();
        QUEUE.addLast(new Toast(parsed.text, parsed.from, parsed.to, Long.MIN_VALUE));
    }

    public static synchronized void render(GuiGraphicsExtractor g, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.font == null || com.tacz.guns.client.compat.TaczClientAccess.screen(mc) instanceof CsgoPanelScreen) return;
        render(g, mc.font, g.guiWidth());
    }

    public static synchronized void render(GuiGraphicsExtractor g, Font font, int screenWidth) {
        long now = System.nanoTime();
        QUEUE.removeIf(toast -> {
            if (toast.startedAt == Long.MIN_VALUE) toast.startedAt = now;
            return now - toast.startedAt >= ENTER_NS + HOLD_NS + EXIT_NS;
        });
        if (QUEUE.isEmpty()) return;
        int slot = 0;
        for (Toast toast : QUEUE) {
            renderOne(g, font, screenWidth, toast, slot++, now);
        }
    }

    private static void renderOne(GuiGraphicsExtractor g, Font font, int screenWidth,
                                  Toast toast, int slot, long now) {
        long elapsed = now - toast.startedAt;
        long total = ENTER_NS + HOLD_NS + EXIT_NS;
        if (elapsed >= total) return;
        int textWidth = font.width(toast.message);
        int width = Math.min(Math.max(1, screenWidth - 24), Math.max(160, textWidth + 36));
        int startX = -width - 12;
        int centerX = (screenWidth - width) / 2;
        int endX = screenWidth + 12;
        int x;
        float alpha;
        if (elapsed < ENTER_NS) {
            float t = clamp01(elapsed / (float) ENTER_NS);
            float eased = 1.0f - (float) Math.pow(1.0f - t, 3.0);
            x = Math.round(startX + (centerX - startX) * eased);
            alpha = smoothstep(t);
        } else if (elapsed < ENTER_NS + HOLD_NS) {
            x = centerX;
            alpha = 1.0f;
        } else {
            float t = clamp01((elapsed - ENTER_NS - HOLD_NS) / (float) EXIT_NS);
            x = Math.round(centerX + (endX - centerX) * (t * t * t));
            alpha = 1.0f - smoothstep(t);
        }
        int y = 8 + slot * (TOAST_H + TOAST_GAP);
        g.fill(x, y, x + width, y + TOAST_H, alpha(0xF011171F, alpha));
        g.fill(x, y, x + width, y + 1, alpha(0xFF000000 | toast.from, alpha));
        g.fill(x, y + TOAST_H - 1, x + width, y + TOAST_H, alpha(0xFF000000 | toast.to, alpha));
        g.fill(x + 6, y + 7, x + 9, y + TOAST_H - 7, alpha(0xFF000000 | toast.from, alpha));
        drawGradientText(g, font, toast.message, x + 16, y + 10, toast.from, toast.to, alpha);
    }

    private static void drawGradientText(GuiGraphicsExtractor g, Font font, String message, int x, int y,
                                         int from, int to, float alpha) {
        int total = Math.max(1, font.width(message));
        int cursor = 0;
        for (int i = 0; i < message.length(); i++) {
            String part = message.substring(i, i + 1);
            float ratio = Math.min(1.0f, cursor / (float) total);
            g.text(font, Component.literal(part), x + cursor, y, alpha(0xFF000000 | mix(from, to, ratio), alpha), false);
            cursor += font.width(part);
        }
    }

    static Parsed parse(String raw) {
        String stripped = raw.replaceAll("§[0-9A-FK-ORa-fk-or]", "").trim();
        Matcher matcher = RGB.matcher(stripped);
        if (matcher.matches()) {
            return new Parsed(matcher.group(3).trim(), hex(matcher.group(1)), hex(matcher.group(2)));
        }
        return new Parsed(stripped, inferFrom(stripped), inferTo(stripped));
    }

    private static int inferFrom(String text) {
        if (containsAny(text, "失败", "无法", "找不到", "权限", "不完整", "错误")) return 0xE56B6B;
        if (containsAny(text, "T 阵营", "恐怖", "潜伏")) return 0xE56B6B;
        if (containsAny(text, "CT", "反恐", "保卫")) return 0x71B7FF;
        if (containsAny(text, "准备", "成功", "创建", "购买", "确认")) return 0x38D9A9;
        if (containsAny(text, "离开", "取消", "观战")) return 0x8A97A5;
        return 0xFFC247;
    }

    private static int inferTo(String text) {
        if (containsAny(text, "失败", "无法", "找不到", "权限", "不完整", "错误")) return 0xFB7299;
        if (containsAny(text, "T 阵营", "恐怖", "潜伏")) return 0xFF8A3A;
        if (containsAny(text, "CT", "反恐", "保卫")) return 0x4A8CFF;
        if (containsAny(text, "准备", "成功", "创建", "购买", "确认")) return 0x86F06C;
        if (containsAny(text, "离开", "取消", "观战")) return 0xC5D0DA;
        return 0xFFE08A;
    }

    private static boolean containsAny(String text, String... keys) {
        for (String key : keys) {
            if (text.contains(key)) return true;
        }
        return false;
    }

    private static int hex(String value) {
        return Integer.parseInt(value, 16) & 0xFFFFFF;
    }

    private static int mix(int from, int to, float ratio) {
        int fr = (from >> 16) & 0xFF, fg = (from >> 8) & 0xFF, fb = from & 0xFF;
        int tr = (to >> 16) & 0xFF, tg = (to >> 8) & 0xFF, tb = to & 0xFF;
        int r = Math.round(fr + (tr - fr) * ratio);
        int g = Math.round(fg + (tg - fg) * ratio);
        int b = Math.round(fb + (tb - fb) * ratio);
        return (r << 16) | (g << 8) | b;
    }

    private static float clamp01(float value) { return Math.max(0.0f, Math.min(1.0f, value)); }
    private static float smoothstep(float value) {
        float v = clamp01(value);
        return v * v * (3.0f - 2.0f * v);
    }

    private static int alpha(int argb, float alpha) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0.0f, Math.min(1.0f, alpha)));
        return (argb & 0x00FFFFFF) | (a << 24);
    }

    record Parsed(String text, int from, int to) {}

    private static final class Toast {
        private final String message;
        private final int from, to;
        private long startedAt;
        private Toast(String message, int from, int to, long startedAt) {
            this.message = message;
            this.from = from;
            this.to = to;
            this.startedAt = startedAt;
        }
    }
}
