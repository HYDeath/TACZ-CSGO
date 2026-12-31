package com.tacz.guns.csgo.client.hud;

/**
 * How large the match UI is. It follows the real pixels of the window, never Minecraft's GUI scale:
 * a window of 1920 x 1080 is 1.0, and the shorter side counts.
 */
public record Scale(float factor) {
    /** Chinese characters cannot be read any more below this. */
    public static final int LEAST_TEXT = 12;

    public static Scale of(int width, int height, float size) {
        return new Scale(Math.max(0.2f, Math.min(height / 1080.0f, width / 1920.0f) * size));
    }

    /** A length that is {@code design} pixels in a window of 1920 x 1080. */
    public int px(float design) { return Math.round(design * factor); }

    public int px(float design, int least) { return Math.max(least, Math.round(design * factor)); }

    /** The size of letters. */
    public int text(float design) { return Math.max(LEAST_TEXT, Math.round(design * factor)); }

    /** The height that one line of letters of this size needs. */
    public static int line(int size) { return Math.round(size * 1.3f); }
}
