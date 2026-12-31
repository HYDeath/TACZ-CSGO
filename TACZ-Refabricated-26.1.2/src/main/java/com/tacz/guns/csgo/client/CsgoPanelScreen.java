package com.tacz.guns.csgo.client;

import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Pane;
import com.tacz.guns.csgo.client.hud.Pane.Look;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import com.tacz.guns.csgo.client.hud.TextBox;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.List;

/**
 * A page around the match: where one is and a few buttons in a strip at the top, panels below it, and what one
 * does next in a row of large buttons at the bottom.
 */
abstract class CsgoPanelScreen extends CsgoPage {
    static final int FAINT = 0xFF5D646C;
    /** Below this width there is no room for a third column. */
    private static final int NARROW = 900;
    /** The width of the content as it was drawn for a window of 1920 x 1080. */
    private static final int WIDTH = 1776;

    record Act(String text, Look look, boolean enabled, Runnable action) {}

    /** The text field the page shows now, or null. */
    private TextBox field;
    private int headerRight;
    /** Left edge and width of everything on the page. */
    int left;
    int across;
    boolean narrow;
    /** A window with few lines has smaller gaps. */
    boolean low;

    CsgoPanelScreen(String title) { super(title); }

    /** Where one is: the first is the brightest. */
    abstract List<String> path();

    /** Buttons in the upper right corner, from right to left, with {@link #header}. */
    abstract void drawHeader();

    /** @param body from the strip at the top to the lower edge of the window */
    abstract void draw(Rect body);

    /** The pages keep their size while the player makes the HUD larger: they fill the window already. */
    private static Scale scale(int width, int height, float size) {
        float whole = Math.min(height / 1080.0f, width / 1920.0f) * Math.min(1.0f, size);
        return new Scale(Math.max(whole, Math.min(0.62f, Math.min(height / 780.0f, width / 1100.0f))));
    }

    @Override
    final void draw() {
        field = null;
        pane.scale(scale(pane.width, pane.height, RenderConfig.CS2_HUD_SIZE.get().floatValue()));
        narrow = pane.width < NARROW;
        low = pane.height < LOW;
        across = Math.min(pane.width - 2 * pane.px(narrow ? 32 : 72), pane.px(WIDTH));
        left = (pane.width - across) / 2;
        int head = pane.px(84);
        pane.canvas().fill(0, 0, pane.width, head, 0xC70A0C0F);
        headerRight = left + across;
        header("关闭", true, this::onClose);
        drawHeader();
        int x = left;
        int size = pane.text(30);
        List<String> path = path();
        for (int i = 0; i < path.size(); i++) {
            if (path.get(i).isEmpty()) continue;
            if (i > 0) x += pane.px(18) + pane.text("/", x + pane.px(18), head / 2, size, headerRight - x, FAINT) + pane.px(18);
            x += pane.text(path.get(i), x, head / 2, size, headerRight - pane.px(20) - x, i == 0 ? HudStyle.TEXT : HudStyle.MUTED);
        }
        int top = head + pane.px(low ? 16 : 32);
        draw(new Rect(left, top, across, pane.height - top));
        if (field == null && getFocused() != null) setFocused(null);
    }

    void header(String text, boolean enabled, Runnable action) {
        int size = pane.text(20);
        int w = pane.buttonWidth(text, size);
        int h = pane.px(48);
        headerRight -= w;
        pane.button(new Rect(headerRight, (pane.px(84) - h) / 2, w, h), text, size, Look.NORMAL, enabled, action);
        headerRight -= pane.px(10, 4);
    }

    /**
     * The large buttons at the bottom.
     *
     * @param main the one step the page is about, at the right, or null
     * @return the lower edge of what stands above them
     */
    int foot(List<Act> others, Act main) {
        int h = pane.px(72);
        int gap = pane.px(14, 5);
        // Below them is room for the answers of the server.
        int y = pane.height - h - (low ? CsgoToastOverlay.height(pane.scale()) + 2 * pane.px(8) : pane.px(108));
        int right = left + across;
        if (main != null) {
            int w = Math.min(pane.px(narrow ? 300 : 540), across / 2);
            int size = pane.text(narrow ? 25 : 31);
            while (size > Scale.LEAST_TEXT && pane.textWidth(main.text(), size) > w - 2 * pane.px(16, 4)) size--;
            pane.button(new Rect(right - w, y, w, h), main.text(), size, main.look(), main.enabled(), main.action());
            right -= w + gap;
        }
        if (!others.isEmpty()) {
            int longest = 0;
            for (Act act : others) longest = Math.max(longest, act.text().length());
            int w = Math.min(pane.px(longest > 6 ? 320 : 200), (right - left - (others.size() - 1) * gap) / others.size());
            // In a small window the letters get smaller before a word is cut.
            int size = pane.text(24);
            for (Act act : others) while (size > Scale.LEAST_TEXT && pane.textWidth(act.text(), size) > w - 2 * pane.px(8, 3)) size--;
            int x = left;
            for (Act act : others) {
                pane.button(new Rect(x, y, w, h), act.text(), size, act.look() == Look.NORMAL ? Look.DARK : act.look(), act.enabled(), act.action());
                x += w + gap;
            }
        }
        return y - pane.px(low ? 16 : 38);
    }

    /** @return what is inside of it, below its title */
    Rect panel(Rect r, String title, String note) {
        Canvas c = pane.canvas();
        c.round(r, pane.px(6, 2), HudStyle.PANEL);
        int pad = pane.px(26, 10);
        int head = pane.px(76);
        int size = pane.text(26);
        int y = r.y() + pane.px(39);
        int w = pane.text(title, r.x() + pad, y, size, r.w() - 2 * pad, HudStyle.TEXT);
        pane.right(note, r.right() - pad, y, pane.text(18), r.w() - 2 * pad - w - pane.px(16, 6), HudStyle.DIM);
        return new Rect(r.x() + pad, r.y() + head, r.w() - 2 * pad, r.h() - head - pane.px(24, 8));
    }

    /** A thin line between two rows. */
    void line(int x, int y, int w) { pane.canvas().fill(x, y, w, 1, 0x1AFFFFFF); }

    /** The buttons of one row, as wide as their texts, or as wide as there is room. */
    void row(Rect r, List<Act> acts) {
        int size = pane.text(20);
        int gap = pane.px(10, 4);
        int whole = -gap;
        for (Act act : acts) whole += pane.buttonWidth(act.text(), size) + gap;
        int x = r.x();
        for (Act act : acts) {
            int w = whole <= r.w() ? pane.buttonWidth(act.text(), size) : (r.w() - (acts.size() - 1) * gap) / acts.size();
            pane.button(new Rect(x, r.y(), w, r.h()), act.text(), size, act.look(), act.enabled(), act.action());
            x += w + gap;
        }
    }

    /** A name and a value between two arrows. @param label the width the name has */
    void choice(Rect r, int label, String name, String value, boolean enabled, java.util.function.IntConsumer step) {
        int size = pane.text(21);
        pane.text(name, r.x(), r.y() + r.h() / 2, size, label, HudStyle.MUTED);
        pane.naming(name + " ");
        int edge = r.h();
        pane.button(new Rect(r.x() + label, r.y(), edge, edge), "‹", pane.text(34), Look.NORMAL, enabled, () -> step.accept(-1));
        pane.button(new Rect(r.right() - edge, r.y(), edge, edge), "›", pane.text(34), Look.NORMAL, enabled, () -> step.accept(1));
        pane.naming("");
        int gap = pane.px(6, 2);
        Rect middle = new Rect(r.x() + label + edge + gap, r.y(), r.w() - label - 2 * (edge + gap), edge);
        pane.canvas().round(middle, pane.px(4, 2), 0x66000000);
        pane.centered(value, middle, size, enabled ? HudStyle.TEXT : HudStyle.OFF);
    }

    void field(TextBox box, Rect r) {
        field = box;
        box.draw(pane, r);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        TextBox box = field;
        if (box != null && box.click(event.x() * gui(), event.y() * gui(), event, doubleClick)) {
            setFocused(box);
            box.setFocused(true);
            return true;
        }
        if (box != null && getFocused() == box) {
            box.setFocused(false);
            setFocused(null);
        }
        return super.mouseClicked(event, doubleClick);
    }
}
