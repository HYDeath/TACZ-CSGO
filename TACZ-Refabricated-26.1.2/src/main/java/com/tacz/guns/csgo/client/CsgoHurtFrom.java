package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

/** A red arc around the crosshair on the side a hit has come from. It stays with that side while the player turns. */
public final class CsgoHurtFrom {
    private static final int RED = 0xFFE8352B;
    /** Hits from nearly the same side are one arc. */
    private static final float SAME_SIDE = 20.0f;
    private static final long STAYS = 400L;
    private static final long FADES = 800L;
    private static final int MOST = 4;

    private static final float[] YAW = new float[MOST];
    private static final float[] STRENGTH = new float[MOST];
    private static final long[] AT = new long[MOST];

    private CsgoHurtFrom() {}

    public static void hit(float yaw, int damage) {
        long now = System.currentTimeMillis();
        int place = 0;
        for (int i = 0; i < MOST; i++) {
            if (now - AT[i] < STAYS + FADES && Math.abs(Mth.wrapDegrees(YAW[i] - yaw)) < SAME_SIDE) {
                place = i;
                break;
            }
            if (AT[i] < AT[place]) place = i;
        }
        YAW[place] = yaw;
        STRENGTH[place] = strength(damage);
        AT[place] = now;
    }

    static float strength(int damage) { return Math.min(1.0f, 0.55f + damage / 100.0f); }

    /** @return how strong an arc is so long after the hit, 0 to 1 */
    static float left(long time) { return time < 0L || time >= STAYS + FADES ? 0.0f : Math.min(1.0f, (STAYS + FADES - time) / (float) FADES); }

    static void render(Canvas c, MatchHudLayout at, LocalPlayer player) {
        long now = System.currentTimeMillis();
        int size = at.scale.px(120, 48);
        float away = at.scale.px(120, 48);
        for (int i = 0; i < MOST; i++) {
            float left = left(now - AT[i]) * STRENGTH[i];
            if (left <= 0.0f) continue;
            float side = (YAW[i] - player.getYRot()) * Mth.DEG_TO_RAD;
            float dx = Mth.sin(side);
            float dy = -Mth.cos(side);
            c.turned(Icons.ARC, at.input.width() / 2.0f + dx * away, at.input.height() / 2.0f + dy * away, size, dx, dy, 0, HudStyle.fade(RED, Math.round(255 * left)));
        }
    }
}
