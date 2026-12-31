package com.tacz.guns.csgo.client;

import com.mojang.authlib.GameProfile;
import com.tacz.guns.client.gameplay.KnifeGunClient;
import com.tacz.guns.compat.lrtactical.MeleeCompatClient;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The top of the screen: the clock or the planted bomb over both scores, and the faces of the two teams. */
public final class CsgoMatchHudOverlay {
    private static final int BOX = 0xB80C0E11;
    private static final int GONE = 0x99787E86;
    private static final int SKULL = 0xFF8B9199;
    /** A planted bomb is red. */
    private static final int PLANTED = 0xFFFF5A3C;
    private static final int PLANTED_LIGHT = 0xFFFFB09E;

    private static final Map<UUID, Identifier> SKINS = new ConcurrentHashMap<>();

    /** The texts change with a packet, twice a second, and not in every frame. */
    private static long textOf = -1L;
    private static final Line TIMER = new Line();
    private static final Line TARGET = new Line();
    /** By side: the terrorists first. */
    private static final Line[] SCORES = {new Line(), new Line()};
    private static final Line[] ALIVE = {new Line(), new Line()};

    private CsgoMatchHudOverlay() {}

    static void render(Canvas c, MatchHudLayout at) {
        if (!CsgoMatchHudState.visible()) return;
        if (textOf != CsgoMatchHudState.receivedAt()) {
            textOf = CsgoMatchHudState.receivedAt();
            TIMER.set(time(CsgoMatchHudState.secondsLeft()));
            SCORES[0].set("", CsgoMatchHudState.tScore());
            SCORES[1].set("", CsgoMatchHudState.ctScore());
            ALIVE[0].set("", alive(CsgoMatchHudState.terrorists()), " 人");
            ALIVE[1].set("", alive(CsgoMatchHudState.counterTerrorists()), " 人");
            TARGET.set("目标 ", CsgoMatchHudState.winTarget());
        }
        // Every face has a texture of its own; everything else is drawn after them in one go.
        faces(c, at, 1, true);
        faces(c, at, 0, true);
        faces(c, at, 1, false);
        faces(c, at, 0, false);
        CsgoDamageReport.render(c, at);
        clock(c, at);
    }

    private static void clock(Canvas c, MatchHudLayout at) {
        Rect r = at.clock;
        int radius = at.scale.px(5, 2);
        // The round lower corners first, so that the colour gets lighter over the whole height.
        int lower = r.h() - radius;
        c.gradient(r.x(), r.y(), r.w(), lower, BOX, BOX, 0x590C0E11, 0x590C0E11);
        c.round(new Rect(r.x(), r.y() + lower, r.w(), radius), radius, Canvas.BOTTOM, 0x590C0E11);
        int center = r.x() + r.w() / 2;
        int time = r.y() + at.timeRow / 2;
        if (CsgoMatchHudState.bombPlanted() && !"ENDED".equals(CsgoMatchHudState.phase())) {
            // As in CS2: a planted bomb takes the place of the clock, and only its beeps tell the time.
            int size = at.scale.px(40, 16);
            c.icon(Icons.C4, center - size / 2, time - size / 2, size, 0, bombTint());
        } else {
            boolean hurry = CsgoMatchHudState.secondsLeft() <= 10 && "LIVE".equals(CsgoMatchHudState.phase());
            c.centered(TIMER, center, time, at.scale.text(34), r.w(), hurry ? HudStyle.WARN : HudStyle.WHITE, false);
        }
        int score = r.y() + at.timeRow + at.scoreRow / 2;
        int below = r.y() + at.timeRow + at.scoreRow + (r.h() - at.timeRow - at.scoreRow) / 2 - at.scale.px(3);
        int divider = at.scale.px(26, 10);
        c.fill(center, score - divider / 2, 1, divider, 0x40FFFFFF);
        for (int side = 0; side < 2; side++) {
            int x = side == 1 ? center - at.clockColumn / 2 : center + 1 + at.clockColumn / 2;
            c.centered(SCORES[side], x, score, at.scale.text(28), at.clockColumn, HudStyle.SIDE[side], false);
            if (!CsgoMatchHudState.tdm()) c.centered(ALIVE[side], x, below, at.scale.text(15), at.clockColumn, HudStyle.MUTED, false);
        }
        if (CsgoMatchHudState.tdm()) c.centered(TARGET, center, below, at.scale.text(15), r.w(), HudStyle.MUTED, false);
    }

    static int alive(List<CsgoMatchHudState.Face> team) {
        int alive = 0;
        for (int i = 0; i < team.size(); i++) if (team.get(i).alive()) alive++;
        return alive;
    }

    /** Both teams stand beside the clock and grow outwards. */
    private static void faces(Canvas c, MatchHudLayout at, int side, boolean pictures) {
        List<CsgoMatchHudState.Face> team = side == 0 ? CsgoMatchHudState.terrorists() : CsgoMatchHudState.counterTerrorists();
        Rect r = side == 0 ? at.terrorists : at.counterTerrorists;
        if (r.empty()) return;
        int size = at.face;
        for (int i = 0; i < team.size(); i++) {
            CsgoMatchHudState.Face face = team.get(i);
            int away = i % at.facesPerRow * at.faceStep;
            int x = side == 1 ? r.right() - size - away : r.x() + away;
            int y = r.y() + i / at.facesPerRow * (at.faceStep + at.faceLine);
            if (pictures) {
                if (face.alive()) c.face(skinOf(face.id(), face.name()), x, y, size, HudStyle.WHITE);
                continue;
            }
            CsgoMates.Mate mate = face.alive() ? CsgoMates.of(face.id()) : null;
            c.fill(x, y + size, size, at.faceLine, face.alive() && mate == null ? CsgoRadar.colorOf(face.id(), side) : GONE);
            // The line below a mate is as long as the health.
            if (mate != null) c.fill(x, y + size, mate.bar(size), at.faceLine, CsgoRadar.colorOf(face.id(), side));
            if (!face.alive()) {
                c.fill(x, y, size, size, BOX);
                int skull = size * 7 / 12;
                c.icon(Icons.SKULL, x + (size - skull) / 2, y + (size - skull) / 2, skull, 0, SKULL);
            }
            if (face.hasBomb() || mate != null && mate.kit()) {
                // Below the face, or over its lower edge where another row follows.
                int bomb = at.carrier;
                int top = y + size + at.faceLine + (team.size() > at.facesPerRow ? -bomb : 0);
                c.icon(face.hasBomb() ? Icons.C4 : Icons.KIT, x + (size - bomb) / 2, top, bomb, 2, HudStyle.SIDE[side]);
            }
        }
    }

    /** A planted bomb blinks. */
    static int bombTint() {
        return System.currentTimeMillis() % 1_000L < 500L ? PLANTED : PLANTED_LIGHT;
    }

    static Identifier skinOf(UUID id, String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && mc.level.getPlayerByUUID(id) instanceof AbstractClientPlayer client) {
            Identifier path = client.getSkin().body().texturePath();
            SKINS.put(id, path);
            return path;
        }
        if (mc.getConnection() != null) {
            var info = mc.getConnection().getPlayerInfo(id);
            if (info != null) {
                Identifier path = info.getSkin().body().texturePath();
                SKINS.put(id, path);
                return path;
            }
        }
        Identifier cached = SKINS.get(id);
        if (cached != null) return cached;
        String profileName = name == null || name.isBlank() ? "Player" : name;
        GameProfile profile = new GameProfile(id, profileName);
        mc.getSkinManager().get(profile).thenAccept(opt ->
                opt.ifPresent(skin -> SKINS.put(id, skin.body().texturePath())));
        return DefaultPlayerSkin.get(profile).body().texturePath();
    }

    /** The wait until the next stab, right below the sight. */
    static void meleeCooldown(Canvas c, MatchHudLayout at, int color) {
        float remain = Math.max(MeleeCompatClient.cooldownProgress(), KnifeGunClient.cooldownProgress());
        if (remain <= 0.0f) return;
        int width = at.scale.px(56, 28);
        int height = at.scale.px(4, 2);
        int x = (at.input.width() - width) / 2;
        int y = at.input.height() / 2 + at.scale.px(28, 14);
        c.fill(x, y, width, height, 0x66000000);
        c.fill(x, y, Math.max(1, Math.round(width * remain)), height, color);
    }

    static String time(int seconds) {
        int safe = Math.max(0, seconds);
        return safe / 60 + (safe % 60 < 10 ? ":0" : ":") + safe % 60;
    }
}
