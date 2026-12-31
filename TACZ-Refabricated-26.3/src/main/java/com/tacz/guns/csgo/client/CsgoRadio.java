package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.RadialMenu;
import com.tacz.guns.csgo.client.hud.Scale;
import com.tacz.guns.csgo.client.hud.Shape;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoRadio;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.locale.Language;

import java.util.Locale;

/**
 * The radio of CS2: as long as the key is held the mouse chooses one of eight lines, which only the own side reads
 * once the key is let go. A short press pings instead (cl_radial_radio_tap_to_ping). The player goes on walking.
 */
public final class CsgoRadio {
    public static final KeyMapping KEY = TaczKeys.create("key.tacz.csgo_radio.desc", "key.keyboard.z");

    private static final float RING = 92.0f;
    private static final int GLASS = 0xD6121417;
    private static final int CHOSEN = 0xE6ECC86F;
    private static final int DARK = 0xFF14171B;
    /** One field that points to the right, in a square as wide as the radius of the wheel. */
    private static final Shape FIELD = new Shape.Icon(field());

    private static final RadialMenu MENU = new RadialMenu();
    private static final Line[][] TEXT = new Line[2 * RadialMenu.FIELDS][];
    private static final Line LET_GO = new Line();
    private static final Line SENDS = new Line();
    private static String language;
    private static boolean pictured;

    private CsgoRadio() {}

    private static String field() {
        double k = 100.0 / RadialMenu.RADIUS;
        double half = Math.PI / RadialMenu.FIELDS - 0.012;
        double bend = 4.0 / 3.0 * Math.tan(half / 2.0);
        double outer = RadialMenu.RADIUS * k;
        double inner = RING * k;
        double cos = Math.cos(half);
        double sin = Math.sin(half);
        return "M" + at(outer * cos, -outer * sin) + "C" + at(outer * (cos + bend * sin), -outer * (sin - bend * cos)) + " " + at(outer * (cos + bend * sin), outer * (sin - bend * cos))
                + " " + at(outer * cos, outer * sin) + "L" + at(inner * cos, inner * sin) + "C" + at(inner * (cos + bend * sin), inner * (sin - bend * cos)) + " "
                + at(inner * (cos + bend * sin), -inner * (sin - bend * cos)) + " " + at(inner * cos, -inner * sin) + "Z";
    }

    private static String at(double x, double y) { return String.format(Locale.ROOT, "%.3f %.3f", x, y + 50.0); }

    static boolean on() { return RenderConfig.CS2_RADIO.get(); }

    private static boolean plays(Minecraft client) {
        LocalPlayer player = client.player;
        return on() && MatchHud.active() && TaczClientAccess.screen(client) == null && player != null && !player.isSpectator() && !player.isDeadOrDying();
    }

    /** Whether this key belongs to the radio now, so that something else of ours on it has to wait for the end of the match. YSM asks it, too: stays public and static. */
    public static boolean takes(KeyMapping mapping) {
        return on() && MatchHud.active() && KeyMappingHelper.getBoundKeyOf(mapping).equals(KeyMappingHelper.getBoundKeyOf(KEY));
    }

    public static void tick(Minecraft client) {
        boolean pressed = false;
        while (KEY.consumeClick()) pressed = true;
        if (!plays(client)) {
            MENU.close();
            return;
        }
        long now = System.nanoTime();
        if (pressed && !MENU.isOpen()) MENU.open(now);
        if (!MENU.isOpen() || KEY.isDown() || pictured) return;
        int choice = MENU.release(now);
        if (choice == RadialMenu.TAPPED) CsgoPings.ping(client);
        else if (choice >= 0) NetworkHandler.sendToServer(new ClientMessageCsgoRadio(first() + choice));
    }

    /** The lines before the round are other ones. */
    private static int first() { return "FREEZE".equals(CsgoMatchHudState.phase()) ? 0 : RadialMenu.FIELDS; }

    /**
     * What the mouse would turn the view by, with the sensitivity of the player.
     *
     * @return whether it moves in the menu, and the view stays
     */
    public static boolean steers(double yaw, double pitch) {
        if (!MENU.isOpen()) return false;
        var options = Minecraft.getInstance().options;
        MENU.move(options.invertMouseX().get() ? -yaw : yaw, options.invertMouseY().get() ? -pitch : pitch, System.nanoTime());
        return true;
    }

    /** For the pictures of the development client. */
    public static void show(double x, double y) {
        pictured = true;
        MENU.open(System.nanoTime() - 1_000_000_000L);
        MENU.move(x, y, System.nanoTime());
    }

    public static void hide() {
        pictured = false;
        MENU.close();
    }

    private static void read(String now) {
        if (now.equals(language)) return;
        language = now;
        for (int i = 0; i < TEXT.length; i++) {
            String[] parts = split(Language.getInstance().getOrDefault("tacz.csgo.radio." + i));
            TEXT[i] = new Line[parts.length];
            for (int k = 0; k < parts.length; k++) TEXT[i][k] = new Line(parts[k]);
        }
    }

    /** Six signs of Chinese fit into one line; what is longer gets two, and words stay whole. */
    static String[] split(String text) {
        boolean words = text.chars().filter(Character::isLetter).allMatch(letter -> letter < 0x2E80);
        if (text.length() <= (words ? 12 : 6)) return new String[]{text};
        int middle = (text.length() + 1) / 2;
        int best = -1;
        for (int i = 1; i < text.length() - 1; i++) {
            if (text.charAt(i) == ' ' && (best < 0 || Math.abs(i - text.length() / 2) < Math.abs(best - text.length() / 2))) best = i;
        }
        if (words && best > 0 || best > 0 && Math.abs(best - middle) <= 1) return new String[]{text.substring(0, best), text.substring(best + 1)};
        return new String[]{text.substring(0, middle), text.substring(middle)};
    }

    static void render(Canvas c, MatchHudLayout at) {
        if (!MENU.shows(System.nanoTime())) return;
        read(Minecraft.getInstance().getLanguageManager().getSelected());
        int width = at.input.width();
        int height = at.input.height();
        c.fill(0, 0, width, height, 0x4D000000);
        float most = 0.48f * height / RadialMenu.RADIUS;
        float scale = Math.min(at.scale.factor(), most);
        float x = width / 2.0f;
        float y = height / 2.0f;
        int size = Math.max(Scale.LEAST_TEXT, Math.round(20.0f * scale));
        // In a small window the letters stay as large as they are, so the wheel grows until the longest line has room.
        int widest = 0;
        for (int i = 0; i < RadialMenu.FIELDS; i++) for (Line words : TEXT[first() + i]) widest = Math.max(widest, words.full(size));
        scale = Math.min(Math.max(scale, widest / 150.0f), most);
        int field = Math.round(RadialMenu.RADIUS * scale);
        int line = Math.max(size + 1, Math.round(25.0f * scale));
        int room = Math.round(150.0f * scale);
        int chosen = MENU.chosen();
        for (int i = 0; i < RadialMenu.FIELDS; i++) {
            double angle = 2.0 * Math.PI * i / RadialMenu.FIELDS;
            float dx = (float) Math.sin(angle);
            float dy = (float) -Math.cos(angle);
            c.spot(FIELD, x + dx * field / 2.0f, y + dy * field / 2.0f, field, dx, dy, i == chosen ? CHOSEN : GLASS);
            Line[] text = TEXT[first() + i];
            int top = Math.round(y + dy * 182.0f * scale) - (text.length - 1) * line / 2;
            for (int k = 0; k < text.length; k++) c.centered(text[k], Math.round(x + dx * 182.0f * scale), top + k * line, size, room, i == chosen ? DARK : HudStyle.TEXT, false);
        }
        c.spot(Icons.DOT, x, y, Math.round(2.0f * (RING - 10.0f) / 0.96f * scale), 1.0f, 0.0f, GLASS);
        int small = Math.max(Scale.LEAST_TEXT, Math.round(17.0f * scale));
        int hint = Math.max(small + 1, Math.round(26.0f * scale));
        String key = KEY.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
        c.centered(LET_GO.set("松开 " + key), Math.round(x), Math.round(y) - hint / 2, small, Math.round(2.0f * (RING - 18.0f) * scale), HudStyle.MUTED, false);
        c.centered(SENDS.set("发给队友"), Math.round(x), Math.round(y) + hint / 2, small, Math.round(2.0f * (RING - 18.0f) * scale), HudStyle.MUTED, false);
    }
}
