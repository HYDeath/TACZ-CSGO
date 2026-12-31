package com.tacz.guns.csgo.client.hud;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws a screen of the match in real pixels and remembers what can be clicked where.
 *
 * <p>A screen describes itself anew in every frame, so it always fits the window it is in: after a resize
 * there is nothing to move. Only what must outlast a frame is kept here: how far lists are scrolled.
 */
public final class Pane {
    public enum Look {
        /** Light glass, for a button on a panel. */
        NORMAL,
        /** A panel of its own, for a button beside the panels. */
        DARK,
        /** The one step the page is about. */
        GO,
        DANGER,
        CHOSEN
    }

    private record Zone(String name, Rect area, Runnable left, Runnable right, Runnable middle) {
        private Runnable of(int button) { return button == 0 ? left : button == 1 ? right : button == 2 ? middle : null; }
    }

    private static final class Scroll {
        private int offset;
        private int content;
        private Rect view = Rect.NONE;
        private Rect bar = Rect.NONE;
        private int seen;
    }

    private final Int2ObjectMap<Map<String, Line>> lines = new Int2ObjectOpenHashMap<>();
    private final Map<String, List<String>> wrapped = new HashMap<>();
    private final Map<String, Scroll> scrolls = new HashMap<>();
    private final List<Zone> zones = new ArrayList<>();
    private int kept;
    private Canvas c;
    private Scale scale = new Scale(1.0f);
    private double mouseX;
    private double mouseY;
    private Rect clip;
    private Scroll dragged;
    private double dragFrom;
    private int dragOffset;
    private int frame;
    private String tip;
    private String prefix = "";

    public int width;
    public int height;

    public void begin(GuiGraphicsExtractor graphics, float size) {
        Minecraft client = Minecraft.getInstance();
        var window = client.getWindow();
        width = window.getWidth();
        height = window.getHeight();
        scale = Scale.of(width, height, size);
        int gui = Math.max(1, window.getGuiScale());
        mouseX = client.mouseHandler.getScaledXPos(window) * gui;
        mouseY = client.mouseHandler.getScaledYPos(window) * gui;
        if (kept > 600) {
            lines.clear();
            kept = 0;
        }
        if (wrapped.size() > 100) wrapped.clear();
        zones.clear();
        clip = null;
        tip = null;
        prefix = "";
        frame++;
        c = Canvas.begin(graphics);
    }

    /** For a page that is better off with another size than the window alone suggests. */
    public void scale(Scale value) { scale = value; }

    /** Draws the explanation of what the mouse is on, over everything else. */
    public void end() {
        if (tip != null) {
            int size = text(17);
            int pad = px(12, 6);
            int w = Math.min(Math.min(width - 2 * pad, px(640, 300)), textWidth(tip, size) + 2 * pad);
            int h = paragraphHeight(tip, size, w - 2 * pad) + pad;
            int x = Math.clamp((int) mouseX + pad, pad, Math.max(pad, width - w - pad));
            int y = (int) mouseY - h - pad < 0 ? (int) mouseY + 2 * pad : (int) mouseY - h - pad;
            Rect box = new Rect(x, y, w, h);
            c.round(box, px(5), 0xF80A0C0F);
            c.frame(box, px(5), 1, 0x50FFFFFF);
            paragraph(tip, x + pad, y + pad / 2, size, w - 2 * pad, HudStyle.TEXT);
        }
        c.end();
    }

    public Canvas canvas() { return c; }

    public Scale scale() { return scale; }

    public int px(float design) { return scale.px(design); }

    public int px(float design, int least) { return scale.px(design, least); }

    public int text(float design) { return scale.text(design); }

    /** The part of it that is not scrolled out of view. */
    Rect visible(Rect r) {
        if (clip == null) return r;
        int x = Math.max(r.x(), clip.x());
        int y = Math.max(r.y(), clip.y());
        return new Rect(x, y, Math.min(r.right(), clip.right()) - x, Math.min(r.bottom(), clip.bottom()) - y);
    }

    // ── Text; y is the middle of the line ──

    private Line line(String text, int size) {
        Map<String, Line> same = lines.get(size);
        if (same == null) lines.put(size, same = new HashMap<>());
        Line line = same.get(text);
        if (line == null) {
            same.put(text, line = new Line(text));
            kept++;
        }
        return line;
    }

    public int textWidth(String text, int size) { return line(text, size).full(size); }

    /** @return the width it has, at most {@code room} */
    public int text(String text, int x, int y, int size, int room, int color) {
        return room <= 0 ? 0 : c.text(line(text, size), x, y, size, room, color, false);
    }

    public void right(String text, int right, int y, int size, int room, int color) {
        if (room > 0) c.right(line(text, size), right, y, size, room, color, false);
    }

    /** In the middle of the rectangle, both ways. */
    public void centered(String text, Rect r, int size, int color) {
        c.centered(line(text, size), r.x() + r.w() / 2, r.y() + r.h() / 2, size, r.w(), color, false);
    }

    /** The text in as many lines as it needs. */
    private List<String> wrap(String text, int size, int room) {
        return wrapped.computeIfAbsent(size + " " + room + ' ' + text, key -> {
            List<String> result = new ArrayList<>();
            StringBuilder line = new StringBuilder();
            float width = 0;
            for (int i = 0; i < text.length(); i++) {
                line.append(text.charAt(i));
                width += Letters.glyph(text.charAt(i), size).advance;
                if (line.length() == 1 || width <= room) continue;
                // Latin words stay whole, Chinese can break anywhere.
                int cut = line.length() - 1;
                while (cut > 0 && line.charAt(cut) < 0x80 && line.charAt(cut) != ' ' && line.charAt(cut - 1) < 0x80 && line.charAt(cut - 1) != ' ') cut--;
                if (cut == 0) cut = line.length() - 1;
                result.add(line.substring(0, cut));
                line.delete(0, cut);
                width = 0;
                for (int k = 0; k < line.length(); k++) width += Letters.glyph(line.charAt(k), size).advance;
            }
            result.add(line.toString());
            return result;
        });
    }

    private static int step(int size) { return Math.round(size * 1.45f); }

    public int paragraphHeight(String text, int size, int room) { return wrap(text, size, room).size() * step(size); }

    /** Here {@code y} is the upper edge. @return the height, as {@link #paragraphHeight} */
    public int paragraph(String text, int x, int y, int size, int room, int color) {
        int at = y;
        for (String line : wrap(text, size, room)) {
            text(line, x, at + step(size) / 2, size, room, color);
            at += step(size);
        }
        return at - y;
    }

    // ── Mouse ──

    public boolean hovered(Rect r) {
        return r.contains(mouseX, mouseY) && (clip == null || clip.contains(mouseX, mouseY));
    }

    /** Where the mouse is across the rectangle: -1 at its left edge, 1 at the right one, more outside. */
    public float across(Rect r) { return (float) ((mouseX - r.x()) / Math.max(1, r.w()) * 2 - 1); }

    public float along(Rect r) { return (float) ((mouseY - r.y()) / Math.max(1, r.h()) * 2 - 1); }

    public void tip(Rect r, String text) {
        if (!text.isEmpty() && hovered(r)) tip = text;
    }

    /** Goes in front of the names of the buttons that follow, as several lines have the same ones. */
    public void naming(String text) { prefix = text; }

    public void zone(String name, Rect r, Runnable left, Runnable right) {
        zone(name, r, left, right, null);
    }

    public void zone(String name, Rect r, Runnable left, Runnable right, Runnable middle) {
        zones.add(new Zone(prefix + name, clip == null ? r : visible(r), left, right, middle));
    }

    public int buttonWidth(String text, int size) { return textWidth(text, size) + 2 * px(20, 8); }

    public void button(Rect r, String text, int size, Look look, boolean enabled, Runnable action) {
        boolean hot = enabled && hovered(r);
        int radius = px(4, 2);
        switch (look) {
            case DARK, DANGER -> c.round(r, radius, hot ? 0xE0262A30 : HudStyle.PANEL);
            case GO -> c.round(r, radius, !enabled ? 0x90303A2C : hot ? 0xFF5DB23F : HudStyle.GO);
            case CHOSEN -> {
                c.round(r, radius, hot ? 0x40FFFFFF : 0x30FFFFFF);
                c.frame(r, radius, px(2, 1), 0xC0FFFFFF);
            }
            default -> c.round(r, radius, hot ? 0x38FFFFFF : 0x18FFFFFF);
        }
        if (enabled) zone(text, r, action, null);
        int ink = !enabled ? HudStyle.OFF : look == Look.DANGER ? 0xFFE07A6F : look == Look.GO ? HudStyle.WHITE : HudStyle.TEXT;
        if (text.equals("+") || text.equals("−")) {
            // The two signs of the font have different sizes and heights.
            int thick = Math.max(1, size / 10);
            int arm = Math.max(3, size / 4);
            int whole = 2 * arm + thick;
            c.fill(r.x() + (r.w() - whole) / 2, r.y() + (r.h() - thick) / 2, whole, thick, ink);
            if (text.equals("+")) {
                int x = r.x() + (r.w() - whole) / 2 + arm;
                int y = r.y() + (r.h() - thick) / 2;
                c.fill(x, y - arm, thick, arm, ink);
                c.fill(x, y + thick, thick, arm, ink);
            }
            return;
        }
        int pad = px(8, 3);
        centered(text, r.w() > 4 * pad ? new Rect(r.x() + pad, r.y(), r.w() - 2 * pad, r.h()) : r, size, ink);
    }

    // ── Lists that scroll ──

    /**
     * What follows is drawn inside {@code view} until {@link #endScroll}.
     *
     * @return where the content begins, which can be above the view; its width leaves room for the bar
     */
    public Rect beginScroll(String id, Rect view, int content) {
        Scroll scroll = scrolls.computeIfAbsent(id, key -> new Scroll());
        scroll.view = view;
        scroll.content = content;
        scroll.seen = frame;
        scroll.offset = Math.clamp(scroll.offset, 0, Math.max(0, content - view.h()));
        int bar = view.h() > 0 && content > view.h() ? px(6, 4) : 0;
        scroll.bar = bar == 0 ? Rect.NONE : new Rect(view.right() - bar, view.y(), bar, view.h());
        if (bar > 0) {
            int thumb = Math.max(px(30, 14), view.h() * view.h() / content);
            int at = view.y() + (int) ((long) (view.h() - thumb) * scroll.offset / (content - view.h()));
            c.round(scroll.bar, bar / 2, 0x20FFFFFF);
            c.round(new Rect(scroll.bar.x(), at, bar, thumb), bar / 2, dragged == scroll || hovered(scroll.bar) ? 0xC0FFFFFF : 0x60FFFFFF);
        }
        clip = view;
        c.clip(view);
        return new Rect(view.x(), view.y() - scroll.offset, view.w() - (bar == 0 ? 0 : bar + px(8, 4)), content);
    }

    public void endScroll() {
        c.unclip();
        clip = null;
    }

    // ── Events, with the mouse in real pixels ──

    public boolean click(double x, double y, int button) {
        for (Scroll scroll : scrolls.values()) {
            if (button == 0 && scroll.seen == frame && scroll.bar.contains(x, y)) {
                dragged = scroll;
                dragFrom = y;
                dragOffset = scroll.offset;
                return true;
            }
        }
        for (int i = zones.size() - 1; i >= 0; i--) {
            Zone zone = zones.get(i);
            if (!zone.area().contains(x, y)) continue;
            Runnable action = zone.of(button);
            if (action == null) return false;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
            action.run();
            return true;
        }
        return false;
    }

    /** For the scripts that test the game: as a click on the button whose name begins like this, also when it is scrolled away. */
    public boolean press(String name, boolean right) { return press(name, right ? 1 : 0); }

    /** @param button 0 the left one, 1 the right one, 2 the wheel */
    public boolean press(String name, int button) {
        for (Zone zone : zones) {
            Runnable action = zone.of(button);
            if (action == null || !zone.name().startsWith(name)) continue;
            action.run();
            return true;
        }
        return false;
    }

    public boolean drag(double y) {
        if (dragged == null) return false;
        Rect view = dragged.view;
        int thumb = Math.max(px(30, 14), view.h() * view.h() / Math.max(1, dragged.content));
        dragged.offset = dragOffset + (int) ((y - dragFrom) * (dragged.content - view.h()) / Math.max(1, view.h() - thumb));
        return true;
    }

    public void release() { dragged = null; }

    public boolean wheel(double x, double y, double amount) {
        for (Scroll scroll : scrolls.values()) {
            if (scroll.seen != frame || !scroll.view.contains(x, y) || scroll.content <= scroll.view.h()) continue;
            scroll.offset = Math.clamp(scroll.offset - Math.round(amount * px(120, 40)), 0, scroll.content - scroll.view.h());
            return true;
        }
        return false;
    }
}
