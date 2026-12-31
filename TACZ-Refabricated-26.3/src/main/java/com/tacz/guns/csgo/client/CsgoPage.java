package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Pane;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoAction;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/**
 * A screen of the match: it fills the window at any size and follows the size of the match HUD; the GUI scale
 * of the game does not matter. The world behind it is blurred and dark.
 */
public abstract class CsgoPage extends Screen {
    private static final long REFRESH_MS = 2_500L;
    /** Below this height there is room for one message under the buttons. */
    static final int LOW = 700;

    final Pane pane = new Pane();
    float partial;
    private long lastRefreshAt = System.currentTimeMillis();

    CsgoPage(String title) { super(Component.literal(title)); }

    /** Draws everything anew, with {@link #pane}. */
    abstract void draw();

    /** The server sent something new. The page draws from the current state anyway. */
    public void rebuild() {}

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        extractBlurredBackground(g);
        g.fill(0, 0, width, height, 0x73000000);
        TaczClientAccess.hud(minecraft).extractDeferredSubtitles();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        partial = partialTick;
        pane.begin(g, RenderConfig.CS2_HUD_SIZE.get().floatValue());
        draw();
        pane.end();
        if (!toasts()) {
            CsgoToastOverlay.hold();
            return;
        }
        // The answer of the server to what was clicked.
        int most = pane.height < LOW ? 1 : 2;
        if (CsgoToastOverlay.pending()) MatchHud.toasts(g, pane.height - most * (CsgoToastOverlay.height(pane.scale()) + pane.px(8)), most);
    }

    /** For the scripts that test the game. */
    public boolean press(String button, boolean right) { return pane.press(button, right); }

    /** The same for the mouse wheel. */
    public boolean pressWheel(String button) { return pane.press(button, 2); }

    void request(String action) { request(action, ""); }

    void request(String action, String value) {
        NetworkHandler.sendToServer(new ClientMessageCsgoAction(action, value, UUID.randomUUID()));
    }

    /** Whether messages show on this page; otherwise they wait until it is closed. */
    boolean toasts() { return true; }

    /** Which view the page asks for again and again, or null. */
    String refreshes() { return "lobby"; }

    void refresh() { request(refreshes()); }

    @Override
    public void tick() {
        super.tick();
        long now = System.currentTimeMillis();
        if (refreshes() != null && now - lastRefreshAt >= REFRESH_MS) {
            lastRefreshAt = now;
            refresh();
        }
    }

    int gui() { return Math.max(1, minecraft.getWindow().getGuiScale()); }

    static int button(MouseButtonEvent event) {
        return event.button() == TaczKeys.code("key.mouse.left") ? 0 : event.button() == TaczKeys.code("key.mouse.right") ? 1 : event.button() == TaczKeys.code("key.mouse.middle") ? 2 : 3;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return pane.click(event.x() * gui(), event.y() * gui(), button(event));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return pane.drag(event.y() * gui());
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        pane.release();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return pane.wheel(x * gui(), y * gui(), scrollY);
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
}
