package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoPing;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The pings of the own side: a place that somebody looked at, or an enemy, who has mostly gone on since then. Everybody
 * has one, a new one takes the place of the old one. Only the server knows what is pinged.
 */
public final class CsgoPings {
    public static final KeyMapping KEY = TaczKeys.create("key.tacz.csgo_ping.desc", "key.mouse.middle");

    /** Our number: CS2 has none in its files. */
    static final long LASTS = 5_000L;
    private static final long FADES = 600L;
    /** cl_ping_fade_deadzone and cl_ping_fade_distance: so near to the crosshair there is none, and from there on it comes. */
    private static final float HIDDEN = 60.0f;
    private static final float COMES = 300.0f;
    private static final int ENEMY = 0xFFD8483C;
    private static final int HOLE = 0xFF14171B;

    static final class Ping {
        final double x;
        final double y;
        final double z;
        final boolean enemy;
        final int color;
        final long since;
        private final Line name = new Line();
        private final Line distance = new Line();
        private final EdgeMarker mark = new EdgeMarker();

        private Ping(double x, double y, double z, boolean enemy, int color, String name) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.enemy = enemy;
            this.color = color;
            this.since = System.currentTimeMillis();
            this.name.set(name);
        }

        /** 1, and less and less at the end. */
        float strength(long now) { return Math.clamp((since + LASTS - now) / (float) FADES, 0.0f, 1.0f); }
    }

    private static final Map<UUID, Ping> PINGS = new LinkedHashMap<>();

    private CsgoPings() {}

    static boolean on() { return RenderConfig.CS2_PING.get(); }

    /** @param color the number of the player's colour */
    public static void apply(UUID player, String name, int color, boolean enemy, double x, double y, double z) {
        PINGS.remove(player);
        PINGS.put(player, new Ping(x, y, z, enemy, CsgoRadar.COLORS[Math.floorMod(color, CsgoRadar.COLORS.length)], name));
    }

    public static void clear() { PINGS.clear(); }

    static Collection<Ping> shown() {
        if (PINGS.isEmpty() || !on()) return java.util.List.of();
        long now = System.currentTimeMillis();
        PINGS.values().removeIf(ping -> now >= ping.since + LASTS);
        return PINGS.values();
    }

    public static void tick(Minecraft client) {
        boolean pressed = false;
        while (KEY.consumeClick()) pressed = true;
        if (pressed) ping(client);
    }

    /** Asks the server to ping what the player looks at. */
    static void ping(Minecraft client) {
        LocalPlayer player = client.player;
        if (!on() || !MatchHud.active() || TaczClientAccess.screen(client) != null || player == null || player.isSpectator() || player.isDeadOrDying()) return;
        NetworkHandler.sendToServer(new ClientMessageCsgoPing());
    }

    /** @param typing what the open chat covers */
    static void render(Canvas c, MatchHudLayout at, LocalPlayer self, Rect typing) {
        long now = System.currentTimeMillis();
        for (Ping ping : shown()) {
            int icon = at.scale.px(ping.enemy ? 50 : 46, 20);
            int shadow = at.scale.px(3, 2);
            int size = at.scale.text(18);
            int small = at.scale.text(16);
            int line = Scale.line(size) * 9 / 10;
            int below = line + Scale.line(small) * 9 / 10;
            // The tip of the pin stands on the place, and the middle of the diamond where the enemy was.
            int up = ping.enemy ? icon / 2 : icon * 96 / 100;
            int half = Math.max(icon / 2, at.scale.px(90, 45));
            if (!ping.mark.place(at, self, typing, ping.x, ping.y, ping.z, half, up, icon - up + below)) continue;
            float near = Math.clamp((ping.mark.out / at.scale.factor() - HIDDEN) / (COMES - HIDDEN), 0.0f, 1.0f);
            int alpha = Math.round(255 * near * ping.mark.aiming * ping.strength(now));
            if (alpha < 8) continue;
            int color = HudStyle.fade(ping.color, alpha);
            int x = ping.mark.x;
            int top = ping.mark.y - up;
            if (ping.enemy) {
                c.icon(Icons.DIAMOND, x - icon / 2, top, icon, shadow, color);
                c.icon(Icons.DIAMOND_INSIDE, x - icon / 2, top, icon, 0, HudStyle.fade(ENEMY, alpha));
                c.icon(Icons.WARNING, x - icon / 2, top, icon, 0, HudStyle.fade(HudStyle.WHITE, alpha));
            } else {
                c.icon(Icons.PIN, x - icon / 2, top, icon, shadow, color);
                c.icon(Icons.PIN_HOLE, x - icon / 2, top, icon, 0, HudStyle.fade(HOLE, alpha));
            }
            c.centered(ping.name, x, top + icon + line / 2, size, 2 * half, color, true);
            c.centered(ping.distance.set("", (int) Math.round(ping.mark.distance), " 米"), x, top + icon + (line + below) / 2, small, 2 * half, HudStyle.fade(HudStyle.WHITE, alpha), true);
            ping.mark.arrow(c, shadow, color);
        }
    }
}
