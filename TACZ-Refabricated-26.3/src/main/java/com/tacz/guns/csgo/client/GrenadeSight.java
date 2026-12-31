package com.tacz.guns.csgo.client;

import com.tacz.guns.compat.lrtactical.ThrowableCompatClient;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import net.minecraft.client.Minecraft;

/**
 * Lines with marks around the crosshair, to find the same throw again. They come two seconds after the pin is out
 * (cl_grenadecrosshairdelay_* 2), with every grenade (cl_grenadecrosshair_* true), with numbers at the marks
 * (cl_grenadecrosshair_ticklabels true), and the own crosshair stays (cl_grenadecrosshair_keepusercrosshair true).
 * How long the lines are and how far the marks are from each other is ours.
 */
final class GrenadeSight {
    static final int DELAY_TICKS = 40;
    private static final int FADE_TICKS = 5;
    private static final int MARKS = 6;
    /** Of the height of the window, from one mark to the next. */
    private static final float STEP = 1.0f / 36.0f;
    private static final int[][] ARMS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
    private static final Line[] NUMBERS = new Line[MARKS + 1];

    private GrenadeSight() {}

    static float strength(int held) { return Math.clamp((held - DELAY_TICKS) / (float) FADE_TICKS, 0.0f, 1.0f); }

    static void render(Canvas c, MatchHudLayout at) {
        float strength = strength(ThrowableCompatClient.held());
        if (strength <= 0.0f || !Minecraft.getInstance().options.getCameraType().isFirstPerson()) return;
        c.opacity(Math.round(210 * strength));
        int x = at.input.width() / 2;
        int y = at.input.height() / 2;
        float step = at.input.height() * STEP;
        int thick = at.scale.px(2, 1);
        int size = at.scale.text(13);
        for (int pass = 0; pass < 2; pass++) {
            int edge = pass == 0 ? 1 : 0;
            int color = pass == 0 ? 0x80000000 : 0xFFFFFFFF;
            for (int[] arm : ARMS) {
                piece(c, x, y, arm, step, MARKS * step, thick, edge, color);
                for (int mark = 1; mark <= MARKS; mark++) {
                    int across = Math.round(step * (mark % 2 == 0 ? 0.5f : 0.28f));
                    piece(c, x, y, arm, mark * step - thick / 2.0f, mark * step - thick / 2.0f + thick, across, edge, color);
                    if (pass == 0 || mark % 2 != 0) continue;
                    if (NUMBERS[mark] == null) NUMBERS[mark] = new Line().set("", mark);
                    int away = Math.round(mark * step);
                    int beside = across / 2 + size * 2 / 3 + 1;
                    c.centered(NUMBERS[mark], x + arm[0] * away + Math.abs(arm[1]) * beside, y + arm[1] * away + Math.abs(arm[0]) * beside, size, 3 * size, 0xFFFFFFFF, true);
                }
            }
        }
        c.opacity(255);
    }

    private static void piece(Canvas c, int x, int y, int[] arm, float from, float to, int wide, int edge, int color) {
        int near = Math.round(from) - edge;
        int length = Math.round(to) + edge - near;
        int half = wide / 2 + edge;
        int across = wide + 2 * edge;
        if (arm[0] != 0) c.fill(arm[0] > 0 ? x + near : x - near - length, y - half, length, across, color);
        else c.fill(x - half, arm[1] > 0 ? y + near : y - near - length, across, length, color);
    }
}
