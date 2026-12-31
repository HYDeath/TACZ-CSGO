package com.tacz.guns.csgo.client;

import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.joml.Vector3d;

/** Shows the terrorists where their C4 lies. */
final class CsgoBombMarker {
    /** Closer than this it is gone, and it fades over the next block and a half. */
    private static final double NEAR = 2.0;
    private static final double FADE = 1.5;
    /** The bomb lies on the ground; the icon points at the middle of it. */
    private static final double MIDDLE = 0.2;

    private static final Line DISTANCE = new Line();
    private static final Vector3d BOMB = new Vector3d();
    private static final EdgeMarker MARK = new EdgeMarker();

    private CsgoBombMarker() {}

    /** @param typing what the open chat covers */
    static void render(Canvas c, MatchHudLayout at, LocalPlayer self, Rect typing) {
        if (CsgoMatchHudState.tdm() || "ENDED".equals(CsgoMatchHudState.phase()) || CsgoMatchHudState.sideOf(self.getUUID()) != 0) return;
        if (!BridgeBombClient.lying(BOMB)) return;
        int icon = at.scale.px(38, 20);
        int shadow = at.scale.px(3, 2);
        int size = at.scale.text(19);
        int line = Scale.line(size) + at.scale.px(2);
        int half = Math.max(icon / 2, 2 * size);
        if (!MARK.place(at, self, typing, BOMB.x, BOMB.y + MIDDLE, BOMB.z, half, icon / 2, icon / 2 + line) || MARK.distance <= NEAR) return;

        // It must not hide an enemy: faint around the crosshair and while aiming.
        int reach = at.sight.w() / 2;
        float strength = (0.35f + 0.65f * Mth.clamp((MARK.out - reach * 0.5f) / reach, 0.0f, 1.0f)) * MARK.aiming;
        strength *= (float) Mth.clamp((MARK.distance - NEAR) / FADE, 0.0, 1.0);
        int alpha = Math.round(255 * strength);
        if (alpha < 8) return;

        int color = HudStyle.fade(BridgeBombClient.isDropped() ? HudStyle.T : CsgoMatchHudOverlay.bombTint(), alpha);
        c.icon(Icons.C4, MARK.x - icon / 2, MARK.y - icon / 2, icon, shadow, color);
        DISTANCE.set("", (int) Math.round(MARK.distance), " 米");
        c.centered(DISTANCE, MARK.x, MARK.y + icon / 2 + line / 2, size, 3 * half, HudStyle.fade(HudStyle.WHITE, alpha), true);
        MARK.arrow(c, shadow, color);
    }
}
