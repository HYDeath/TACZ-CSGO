package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * After a round: how much damage the player did to every enemy and got back, in how many hits. It stands below the
 * faces of the enemies. The server sends it when the round is over and takes it back when the next one begins.
 */
public final class CsgoDamageReport {
    public record Entry(UUID enemy, int dealt, int hits, int taken, int hitsTaken) {}

    private static final int BACK = 0xBD0C0E11;
    private static final int NOTHING = 0x47FFFFFF;
    private static final Line GIVEN = new Line("你打出");
    private static final Line TAKEN = new Line("你受到");
    private static final Line DASH = new Line("–");

    /** One number with its hits. */
    private static final class Cell {
        final Line points = new Line();
        final Line hits = new Line();
        boolean any;

        void set(int damage, int count) {
            any = damage > 0;
            points.set("", damage);
            hits.set("×", count);
        }
    }

    private static Map<UUID, Entry> entries = Map.of();
    private static int round;
    private static final List<Cell[]> CELLS = new ArrayList<>();
    /** Whose cells these are. */
    private static List<CsgoMatchHudState.Face> cellsOf;

    private CsgoDamageReport() {}

    public static void apply(List<Entry> told) {
        Map<UUID, Entry> all = new HashMap<>();
        for (Entry entry : told) all.put(entry.enemy(), entry);
        entries = all;
        round = CsgoMatchHudState.roundNumber();
        cellsOf = null;
    }

    public static void clear() { apply(List.of()); }

    /** Below whose faces it stands now: 0 for the terrorists, 1 for the counter-terrorists, -1 while there is none. */
    static int below(UUID self) {
        if (entries.isEmpty() || round != CsgoMatchHudState.roundNumber()) return -1;
        int side = CsgoMatchHudState.sideOf(self);
        return side > 1 ? -1 : 1 - side;
    }

    static void render(Canvas c, MatchHudLayout at) {
        Rect r = at.report;
        if (r.empty()) return;
        int side = at.input.report();
        List<CsgoMatchHudState.Face> enemies = side == 0 ? CsgoMatchHudState.terrorists() : CsgoMatchHudState.counterTerrorists();
        if (cellsOf != enemies) read(enemies);
        // It fades out where the words begin.
        int fade = Math.min(at.scale.px(80, 12), r.w() / 4);
        boolean right = side == 0;
        c.across(new Rect(right ? r.right() - fade : r.x(), r.y(), fade, r.h()), right ? BACK : BACK & 0xFFFFFF, right ? BACK & 0xFFFFFF : BACK);
        c.fill(right ? r.x() : r.x() + fade, r.y(), r.w() - fade, r.h(), BACK);
        int text = at.reportText;
        int small = at.scale.text(13);
        int words = at.scale.text(16);
        int gap = at.scale.px(2, 1);
        boolean both = roomForHits(Math.min(enemies.size(), CELLS.size()), text, small, gap, at.reportStep + gap);
        for (int row = 0; row < 2; row++) {
            int y = r.y() + (r.h() - 2 * at.reportLine) / 2 + row * at.reportLine + at.reportLine / 2;
            int color = row == 0 ? HudStyle.WHITE : HudStyle.LOST;
            if (at.reportWords > 0) {
                Line name = row == 0 ? GIVEN : TAKEN;
                if (right) c.text(name, r.right() - at.reportWords + at.scale.px(12, 4), y, words, at.reportWords, color, true);
                else c.right(name, r.x() + at.reportWords - at.scale.px(12, 4), y, words, at.reportWords, color, true);
            }
            for (int i = 0; i < enemies.size() && i < CELLS.size(); i++) {
                Cell cell = CELLS.get(i)[row];
                int middle = at.reportMiddle(i);
                if (!cell.any) {
                    c.centered(DASH, middle, y, text, at.reportStep, NOTHING, false);
                    continue;
                }
                int points = cell.points.full(text);
                int hits = cell.hits.full(small);
                int x = middle - (both ? points + gap + hits : points) / 2;
                c.text(cell.points, x, y, text, at.reportStep, color, true);
                if (both) c.text(cell.hits, x + points + gap, y + Scale.line(text) / 8, small, hits, HudStyle.fade(color, 191), true);
            }
        }
    }

    /** The number of hits stands behind all of them or behind none. */
    private static boolean roomForHits(int count, int text, int small, int gap, int room) {
        for (int i = 0; i < count; i++) {
            for (Cell cell : CELLS.get(i)) if (cell.any && cell.points.full(text) + gap + cell.hits.full(small) > room) return false;
        }
        return true;
    }

    private static void read(List<CsgoMatchHudState.Face> enemies) {
        cellsOf = enemies;
        while (CELLS.size() < enemies.size()) CELLS.add(new Cell[]{new Cell(), new Cell()});
        for (int i = 0; i < enemies.size(); i++) {
            Entry entry = entries.get(enemies.get(i).id());
            CELLS.get(i)[0].set(entry == null ? 0 : entry.dealt(), entry == null ? 0 : entry.hits());
            CELLS.get(i)[1].set(entry == null ? 0 : entry.taken(), entry == null ? 0 : entry.hitsTaken());
        }
    }
}
