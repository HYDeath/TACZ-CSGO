package com.tacz.guns.csgo.client;

import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoAction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import com.tacz.guns.client.input.TaczKeys;
import net.minecraft.network.chat.Component;

import java.util.UUID;

abstract class CsgoPanelScreen extends Screen {
    static final int BACKDROP = 0x8A070A0E;
    static final int PANEL = 0xD811171F;
    static final int PANEL_SOFT = 0xE617212B;
    static final int BAR = 0xE8202B36;
    static final int LINE = 0xFF4E6377;
    static final int TEXT = 0xFFE7EEF4;
    static final int MUTED = 0xFF8A97A5;
    static final int DIM = 0xFF52606E;
    static final int AMBER = 0xFFFFC247;
    static final int GREEN = 0xFF65D184;
    static final int RED = 0xFFE56B6B;
    static final int BLUE = 0xFF71B7FF;

    static final int DESIGN_W = 920;
    static final int DESIGN_H = 480;

    int left;
    int top;
    int panelWidth;
    int panelHeight;
    float uiScale = 1f;
    float textScale = 1f;
    private int headerRightX;
    private long lastRefreshAt;

    CsgoPanelScreen(String title) {
        super(Component.literal(title));
    }

    @Override
    protected void init() {
        rebuild();
    }

    public void rebuild() {
        clearWidgets();
        float availW = Math.max(80, width - 24);
        float availH = Math.max(80, height - 24);
        float fit = Math.min(availW / DESIGN_W, availH / DESIGN_H);
        float guiScale = 2f;
        if (minecraft != null && minecraft.getWindow() != null) {
            guiScale = Math.max(1f, (float) minecraft.getWindow().getGuiScale());
        }
        float desired = 2f / guiScale;
        uiScale = Math.max(0.01f, Math.min(fit, desired));
        textScale = uiScale;
        panelWidth = Math.max(1, Math.round(DESIGN_W * uiScale));
        panelHeight = Math.max(1, Math.round(DESIGN_H * uiScale));
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        headerRightX = left + panelWidth - sw(12);
        addPanelWidgets();
    }

    protected abstract void addPanelWidgets();

    @Override
    public void tick() {
        super.tick();
        if (this instanceof CsgoBuyScreen) return;
        long now = System.currentTimeMillis();
        if (now - lastRefreshAt >= 2500L) {
            lastRefreshAt = now;
            String view = CsgoBuyClientState.view();
            if ("lobby".equals(view) || "admin".equals(view)) request(view);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, BACKDROP);
        panel(g, left, top, left + panelWidth, top + panelHeight, PANEL);
        panel(g, left + sw(6), top + sh(6), left + panelWidth - sw(6), top + sh(36), BAR);
        g.fill(left + sw(12), top + sh(36), left + panelWidth - sw(12), top + sh(37), LINE);
        g.fill(left + sw(8), top + sh(10), left + sw(12), top + panelHeight - sh(10), AMBER);
    }

    void renderWidgets(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    void panel(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
        g.fill(x1 + 3, y1, x2 - 3, y2, color);
        g.fill(x1, y1 + 3, x2, y2 - 3, color);
        g.fill(x1 + 1, y1 + 1, x2 - 1, y1 + 3, color);
        g.fill(x1 + 1, y2 - 3, x2 - 1, y2 - 1, color);
        g.fill(x1, y1 + 5, x1 + 1, y2 - 5, LINE);
        g.fill(x2 - 1, y1 + 5, x2, y2 - 5, LINE);
        g.fill(x1 + 5, y1, x2 - 5, y1 + 1, 0xAA91A8BC);
        g.fill(x1 + 5, y2 - 1, x2 - 5, y2, 0xAA1B2731);
    }

    int sx(int designX) { return left + Math.round(designX * uiScale); }
    int sy(int designY) { return top + Math.round(designY * uiScale); }
    int sw(int designW) { return Math.max(1, Math.round(designW * uiScale)); }
    int sh(int designH) { return Math.max(1, Math.round(designH * uiScale)); }

    void title(GuiGraphicsExtractor g, String value) {
        drawScaledText(g, Component.literal(value), sx(18), sy(14), TEXT);
    }

    void text(GuiGraphicsExtractor g, String value, int x, int y, int color) {
        drawScaledText(g, Component.literal(value), x, y, color);
    }

    void section(GuiGraphicsExtractor g, String value, int x, int y) {
        section(g, value, x, y, innerRight() - x);
    }

    void section(GuiGraphicsExtractor g, String value, int x, int y, int columnWidth) {
        drawScaledText(g, Component.literal(value), x, y, AMBER);
        g.fill(x, y + sh(13), x + Math.max(1, columnWidth), y + sh(14), LINE);
    }

    int innerRight() {
        return left + panelWidth - sw(12);
    }

    void status(GuiGraphicsExtractor g) {
        CsgoToastOverlay.render(g, font, width);
    }

    void drawScaledText(GuiGraphicsExtractor g, Component value, int x, int y, int color) {
        if (nativeTextScale()) {
            g.text(font, value, x, y, color, false);
            return;
        }
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(textScale, textScale);
        g.text(font, value, 0, 0, color, false);
        pose.popMatrix();
    }

    boolean nativeTextScale() {
        return textScale > 0.999f && textScale <= 1.001f;
    }

    CsgoTextButton button(int x, int y, int w, int h, String label, Runnable action) {
        CsgoTextButton button = new CsgoTextButton(x, y, w, h, label, action, textScale);
        addRenderableWidget(button);
        return button;
    }

    CsgoTextButton buttonD(int designX, int designY, int designW, int designH, String label, Runnable action) {
        return button(sx(designX), sy(designY), sw(designW), sh(designH), label, action);
    }

    CsgoTextButton headerButton(int designW, String label, Runnable action) {
        int w = sw(designW);
        headerRightX -= w;
        CsgoTextButton button = button(headerRightX, sy(8), w, sh(20), label, action);
        headerRightX -= sw(6);
        return button;
    }

    void request(String action) { request(action, ""); }

    void request(String action, String value) {
        NetworkHandler.sendToServer(new ClientMessageCsgoAction(action, value, UUID.randomUUID()));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (TaczKeys.is(event.key(), "key.keyboard.escape")) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    static final class CsgoTextButton extends Button {
        private final float textScale;

        CsgoTextButton(int x, int y, int width, int height, String label, Runnable action, float textScale) {
            super(x, y, width, height, Component.literal(label), ignored -> action.run(), DEFAULT_NARRATION);
            this.textScale = textScale;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int bg = active ? (isHoveredOrFocused() ? 0xFF33485A : 0xFF20303D) : 0xFF151C23;
            int fg = active ? TEXT : 0xFF6A7480;
            g.fill(getX() + 2, getY(), getX() + width - 2, getY() + height, bg);
            g.fill(getX(), getY() + 2, getX() + width, getY() + height - 2, bg);
            g.fill(getX() + 3, getY(), getX() + width - 3, getY() + 1, isHoveredOrFocused() ? AMBER : LINE);
            g.fill(getX() + 3, getY() + height - 1, getX() + width - 3, getY() + height, LINE);
            g.fill(getX(), getY() + 4, getX() + 1, getY() + height - 4, isHoveredOrFocused() ? AMBER : LINE);
            g.fill(getX() + width - 1, getY() + 4, getX() + width, getY() + height - 4, LINE);
            var font = Minecraft.getInstance().font;
            int textW = Math.max(1, Math.round(font.width(getMessage()) * textScale));
            int textX = getX() + Math.max(2, (width - textW) / 2);
            int textY = getY() + Math.max(1, (height - Math.round(8 * textScale)) / 2);
            if (textScale > 0.999f && textScale <= 1.001f) {
                g.text(font, getMessage(), textX, textY, fg, false);
                return;
            }
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(textX, textY);
            pose.scale(textScale, textScale);
            g.text(font, getMessage(), 0, 0, fg, false);
            pose.popMatrix();
        }
    }
}
