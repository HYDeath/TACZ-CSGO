package com.tacz.guns.csgo.client.hud;

import com.tacz.guns.csgo.client.hud.Letters.Glyph;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.StringDecomposer;

import java.util.Arrays;

/**
 * A line of text that is laid out, and cut to its space, only when the text, its size or the space changes.
 * Colours inside the text are kept; other styles are not drawn.
 */
public final class Line {
    private Object source = "";
    private int number = Integer.MIN_VALUE;
    private String front = "";
    private String back = "";

    private boolean laid;
    private int size;
    private int generation = -1;
    private int room = -1;
    private int full;
    private int width;
    private int count;
    private float pen;
    /** Between two letters, as a part of the size. */
    private float spacing;
    /** How many letters have room. */
    int shown;
    /** What stands at the end of a text that was cut, or null. */
    Glyph points;
    int pointsAt;
    Glyph[] glyphs = new Glyph[8];
    int[] xs = new int[8];
    /** 0 where the text has no colour of its own. */
    int[] colors = new int[8];

    public Line() {}

    public Line(String text) { set(text); }

    /** Letters that stand apart, for a large title. */
    public Line spaced(float share) {
        spacing = share;
        return this;
    }

    public Line set(String value) {
        if (!value.equals(source)) change(value);
        return this;
    }

    public Line set(Component value) {
        if (value != source) change(value);
        return this;
    }

    /** A number, optionally with something in front of it; no text is built while it stays the same. */
    public Line set(String before, int value) { return set(before, value, ""); }

    public Line set(String before, int value, String after) {
        if (number != value || !before.equals(front) || !after.equals(back)) {
            change(before + value + after);
            number = value;
            front = before;
            back = after;
        }
        return this;
    }

    private void change(Object value) {
        source = value;
        number = Integer.MIN_VALUE;
        laid = false;
    }

    public boolean empty() { return source instanceof String text && text.isEmpty(); }

    /** The width of the whole text in real pixels. */
    public int full(int size) {
        if (!laid || this.size != size || generation != Atlas.generation()) lay(size);
        return full;
    }

    /** Cuts the text to {@code most} pixels and returns the width it has then. */
    public int fit(int size, int most) {
        full(size);
        int space = Math.max(0, Math.min(most, full));
        if (space == room) return width;
        room = space;
        shown = count;
        points = null;
        width = full;
        if (space < full) cut();
        return width;
    }

    private void lay(int size) {
        this.size = size;
        generation = Atlas.generation();
        laid = true;
        room = -1;
        count = 0;
        pen = 0;
        if (source instanceof Component component) component.getVisualOrderText().accept((index, style, code) -> add(style, code));
        else StringDecomposer.iterateFormatted((String) source, Style.EMPTY, (index, style, code) -> add(style, code));
        full = (int) Math.ceil(count == 0 ? 0 : pen - spacing * size);
    }

    private boolean add(Style style, int code) {
        TextColor color = style.getColor();
        put(Letters.glyph(code, size), color == null ? 0 : 0xFF000000 | color.getValue());
        return true;
    }

    private void put(Glyph glyph, int color) {
        if (count == glyphs.length) {
            glyphs = Arrays.copyOf(glyphs, 2 * count);
            xs = Arrays.copyOf(xs, 2 * count);
            colors = Arrays.copyOf(colors, 2 * count);
        }
        glyphs[count] = glyph;
        xs[count] = Math.round(pen);
        colors[count++] = color;
        pen += glyph.advance + spacing * size;
    }

    /** Leaves out what has no room and ends with three points. */
    private void cut() {
        points = Letters.glyph('…', size);
        shown = count;
        while (shown > 0 && xs[shown - 1] + glyphs[shown - 1].advance + points.advance > room) shown--;
        while (true) {
            pointsAt = shown == 0 ? 0 : Math.round(xs[shown - 1] + glyphs[shown - 1].advance);
            width = (int) Math.ceil(pointsAt + points.advance);
            if (width <= room) return;
            if (shown == 0) break;
            shown--;
        }
        points = null;
        width = 0;
    }
}
