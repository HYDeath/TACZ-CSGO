package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Short messages about the lobby and the shop.
 */
public final class CsgoToastOverlay {
    private static final Pattern RGB = Pattern.compile("^rgb:([0-9a-fA-F]{6}):([0-9a-fA-F]{6}):(.*)$");
    private static final long ENTER_NS = 300_000_000L;
    private static final long HOLD_NS = 2_400_000_000L;
    private static final long EXIT_NS = 280_000_000L;
    private static final int MAX_ACTIVE = 3;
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
        QUEUE.addLast(new Toast(parsed.text, parsed.color, Long.MIN_VALUE));
    }

    public static synchronized void clear() {
        QUEUE.clear();
        lastPushed = "";
    }

    static synchronized boolean pending() { return !QUEUE.isEmpty(); }

    /** While the result of a round has the only place for messages, they wait and are shown after it. */
    static synchronized void hold() {
        long now = System.nanoTime();
        for (Toast toast : QUEUE) if (toast.startedAt != Long.MIN_VALUE) toast.startedAt = now - ENTER_NS;
    }

    /** The height of one message. */
    static int height(Scale scale) { return Scale.line(scale.text(17)) + 2 * scale.px(6, 2); }

    /**
     * In a match below the result of the round, over a page at its lower edge.
     *
     * @param most how many are shown at once: the newest
     */
    static synchronized int count() { return QUEUE.size(); }

    /** From one message to the next. */
    static int step(Scale scale) { return height(scale) + scale.px(8, 3); }

    static synchronized void render(Canvas c, Rect area, Scale scale, int most) {
        long now = System.nanoTime();
        if (QUEUE.isEmpty()) return;
        QUEUE.removeIf(toast -> {
            if (toast.startedAt == Long.MIN_VALUE) toast.startedAt = now;
            return now - toast.startedAt >= ENTER_NS + HOLD_NS + EXIT_NS;
        });
        if (area.empty()) return;
        int slot = 0;
        int skip = Math.max(0, QUEUE.size() - most);
        for (Toast toast : QUEUE) {
            if (skip-- > 0) continue;
            renderOne(c, area, scale, area.y() + slot++ * step(scale), toast, now - toast.startedAt);
        }
    }

    private static void renderOne(Canvas c, Rect area, Scale scale, int y, Toast toast, long elapsed) {
        float strength = elapsed < ENTER_NS ? smoothstep(elapsed / (float) ENTER_NS)
                : elapsed < ENTER_NS + HOLD_NS ? 1.0f
                : 1.0f - smoothstep((elapsed - ENTER_NS - HOLD_NS) / (float) EXIT_NS);
        int alpha = Math.round(255 * strength);
        if (alpha < 8) return;
        c.opacity(alpha);
        int size = scale.text(17);
        int height = height(scale);
        int pad = scale.px(16, 6);
        int dot = scale.px(8, 5);
        int room = area.w() - 2 * pad - 2 * dot;
        int width = toast.line.fit(size, room) + 2 * pad + 2 * dot;
        int x = area.x() + (area.w() - width) / 2;
        c.round(new Rect(x, y, width, height), scale.px(5, 2), 0xE00E1013);
        c.round(new Rect(x + pad, y + (height - dot) / 2, dot, dot), dot / 2, 0xFF000000 | toast.color);
        c.text(toast.line, x + pad + 2 * dot, y + height / 2, size, room, HudStyle.TEXT, false);
        c.opacity(255);
    }

    static Parsed parse(String raw) {
        String stripped = raw.replaceAll("§[0-9A-FK-ORa-fk-or]", "").trim();
        Matcher matcher = RGB.matcher(stripped);
        if (matcher.matches()) {
            return new Parsed(matcher.group(3).trim(), hex(matcher.group(1)));
        }
        return new Parsed(stripped, inferColor(stripped));
    }

    private static int inferColor(String text) {
        if (containsAny(text, "失败", "无法", "找不到", "权限", "不完整", "错误")) return 0xE56B6B;
        if (containsAny(text, "潜伏")) return 0xECC86F;
        if (containsAny(text, "保卫")) return 0x71B7FF;
        if (containsAny(text, "准备", "成功", "创建", "购买", "确认")) return 0x38D9A9;
        if (containsAny(text, "离开", "取消", "观战")) return 0x8A97A5;
        return 0xFFC247;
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

    private static float clamp01(float value) { return Math.max(0.0f, Math.min(1.0f, value)); }
    private static float smoothstep(float value) {
        float v = clamp01(value);
        return v * v * (3.0f - 2.0f * v);
    }

    record Parsed(String text, int color) {}

    private static final class Toast {
        private final Line line;
        private final int color;
        private long startedAt;

        private Toast(String message, int color, long startedAt) {
            this.line = new Line(message);
            this.color = color;
            this.startedAt = startedAt;
        }
    }
}
