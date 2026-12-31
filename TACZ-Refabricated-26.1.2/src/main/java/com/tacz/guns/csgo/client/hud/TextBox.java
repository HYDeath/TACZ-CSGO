package com.tacz.guns.csgo.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.IMEPreeditOverlay;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.network.chat.Component;

/** The game's text field, which knows keys, the clipboard and input methods, drawn as the pages of the match are. */
public final class TextBox extends EditBox {
    private static final long BLINK_MS = 500L;

    private final Line line = new Line();
    private IMEPreeditOverlay preedit;
    private Rect area = Rect.NONE;
    /** The other end of what is selected. */
    private int mark;
    /** The first letter that is shown, where they stand, and their size. */
    private int from;
    private int textX;
    private int size = Scale.LEAST_TEXT;
    private int lines = 10;
    private long changed;

    public TextBox(String name, int maxLength) {
        super(Minecraft.getInstance().font, 0, 0, 100, 12, Component.literal(name));
        setMaxLength(maxLength);
        setBordered(false);
    }

    @Override
    public boolean preeditUpdated(PreeditEvent event) {
        preedit = event == null ? null : new IMEPreeditOverlay(event, Minecraft.getInstance().font, lines);
        return super.preeditUpdated(event);
    }

    @Override
    public void setHighlightPos(int position) {
        super.setHighlightPos(position);
        mark = Math.clamp(position, 0, getValue().length());
        changed = System.currentTimeMillis();
    }

    private int width(int start, int end) {
        float width = 0;
        String text = getValue();
        for (int i = start; i < end; ) {
            int code = text.codePointAt(i);
            width += Letters.glyph(code, size).advance;
            i += Character.charCount(code);
        }
        return Math.round(width);
    }

    /** The place between two letters that is nearest to this pixel. */
    private int place(double x) {
        String text = getValue();
        float at = textX;
        for (int i = from; i < text.length(); ) {
            int code = text.codePointAt(i);
            float advance = Letters.glyph(code, size).advance;
            if (x < at + advance / 2) return i;
            at += advance;
            i += Character.charCount(code);
        }
        return text.length();
    }

    public void draw(Pane pane, Rect r) {
        Canvas c = pane.canvas();
        area = pane.visible(r);
        size = pane.text(22);
        int radius = pane.px(4, 2);
        c.round(r, radius, 0x8C000000);
        c.frame(r, radius, isFocused() ? pane.px(2, 1) : 1, isFocused() ? 0xE0FFFFFF : 0x40FFFFFF);
        int pad = pane.px(14, 5);
        int room = r.w() - 2 * pad;
        String text = getValue();
        int cursor = Math.min(getCursorPosition(), text.length());
        from = Math.min(from, cursor);
        while (from < cursor && width(from, cursor) > room) from += Character.charCount(text.codePointAt(from));
        // After something was deleted there can be room for letters further left again.
        while (from > 0 && width(from - 1, text.length()) <= room) from--;
        int to = text.length();
        while (to > cursor && width(from, to) > room) to--;
        textX = r.x() + pad;
        int middle = r.y() + r.h() / 2;
        int half = Math.round(size * 0.62f);
        if (isFocused() && mark != cursor) {
            int start = Math.max(from, Math.min(mark, cursor));
            int end = Math.min(to, Math.max(mark, cursor));
            if (end > start) c.fill(textX + width(from, start), middle - half, width(start, end), 2 * half, 0x804A7FC0);
        }
        c.text(line.set(text.substring(from, to)), textX, middle, size, room + size, HudStyle.TEXT, false);
        int caret = textX + width(from, cursor);
        if (isFocused() && preedit == null && (System.currentTimeMillis() - changed) / BLINK_MS % 2 == 0) {
            c.fill(caret, middle - half, Math.max(1, size / 12), 2 * half, HudStyle.WHITE);
        }

        // The input method of the system shows its window where the game says that letters go in.
        int gui = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        int x = caret / gui;
        int y = (middle - half) / gui;
        lines = Math.max(1, 2 * half / gui);
        if (preedit != null && isFocused()) {
            preedit.updateInputPosition(x, y);
            c.graphics().setPreeditOverlay(preedit);
        } else if (canConsumeInput()) {
            Minecraft.getInstance().textInputManager().setTextInputArea(x, y, x + 1, y + lines);
        }
    }

    /** @return whether the click was on this field */
    public boolean click(double x, double y, MouseButtonEvent event, boolean doubleClick) {
        if (!area.contains(x, y)) return false;
        if (doubleClick) {
            moveCursorToEnd(false);
            setHighlightPos(0);
        } else {
            moveCursorTo(place(x), event.hasShiftDown());
        }
        return true;
    }
}
