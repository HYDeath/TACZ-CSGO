package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import com.tacz.guns.csgo.client.hud.Shape;
import com.tacz.guns.network.message.ServerMessageCsgoKill.Person;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

/** The end of a round: a band below the clock says who won, a card below it who was the best. */
public final class CsgoResultPanel {
    static final String[] SIDE_NAME = {"潜伏者", "保卫者"};
    /** In the order of the wire. */
    private static final String[] REASON = {"全歼敌人", "C4 已爆炸", "C4 已拆除", "时间到", ""};
    private static final Shape[] REASON_ICON = {Icons.SKULL, Icons.C4, Icons.KIT, Icons.CLOCK, null};
    private static final int DAMAGE = 1;
    private static final int PLANTED = 2;
    private static final int DEFUSED = 3;
    private static final int NOBODY = 2;

    private static final long OPEN_MS = 200L;
    private static final long CARD_AFTER_MS = 350L;
    private static final long CARD_MS = 250L;
    private static final long FADE_MS = 300L;
    /** The next round ends it; this only if that never comes. */
    private static final long MOST_MS = 25_000L;

    private static long since;
    /** When it began to fade, 0 before that. */
    private static long leaving;
    private static int round;
    private static int winner;
    private static int color;
    private static int reason;
    private static Person best;
    private static Shape bestIcon;
    private static String bestWeapon = "";
    private static final Line TITLE = new Line().spaced(0.19f);
    private static final Line SIDE = new Line();
    private static final Line DOT = new Line("·");
    private static final Line WHY = new Line();
    private static final Line LABEL = new Line("本回合最佳");
    private static final Line NAME = new Line();
    private static final Line DID = new Line();

    private CsgoResultPanel() {}

    /**
     * @param side   0 for the terrorists, 1 for the counter-terrorists
     * @param how    a number of {@link #REASON}
     * @param why    what made {@code hero} the best, 0 for kills
     * @param weapon what the kills were made with, or empty
     */
    public static void round(int side, int how, Person hero, int why, int count, String weapon) {
        since = System.currentTimeMillis();
        leaving = 0L;
        round = CsgoMatchHudState.roundNumber();
        winner = Math.min(side, NOBODY);
        reason = Math.min(how, REASON.length - 1);
        var self = Minecraft.getInstance().player;
        int own = self == null ? NOBODY : CsgoMatchHudState.sideOf(self.getUUID());
        boolean told = own != NOBODY && winner != NOBODY;
        color = winner == NOBODY ? HudStyle.TEXT : told && own != winner ? HudStyle.LOST : HudStyle.SIDE[winner];
        TITLE.set(winner == NOBODY ? "平局" : !told ? SIDE_NAME[winner] + "获胜" : own == winner ? "回合胜利" : "回合失败");
        SIDE.set(told ? SIDE_NAME[winner] + "获胜" : "");
        WHY.set(REASON[reason]);
        best = hero;
        if (hero == null) return;
        NAME.set(hero.name());
        bestWeapon = why == PLANTED || why == DEFUSED ? "" : weapon;
        bestIcon = why == PLANTED ? Icons.C4 : why == DEFUSED ? Icons.KIT : null;
        DID.set(switch (why) {
            case PLANTED -> "安放 C4";
            case DEFUSED -> "拆除 C4";
            case DAMAGE -> "伤害 " + count;
            default -> "击杀 " + count + " 人";
        });
        // Read it now, so that it is there when the card comes.
        if (!bestWeapon.isEmpty()) Icons.of(bestWeapon);
    }

    public static void clear() { since = 0L; }

    static boolean shows() {
        if (since == 0L) return false;
        long now = System.currentTimeMillis();
        if (leaving == 0L && (round != CsgoMatchHudState.roundNumber() || now - since > MOST_MS)) leaving = now;
        if (leaving != 0L && now - leaving >= FADE_MS) since = 0L;
        return since != 0L;
    }

    private static float eased(long time, long length) {
        float left = 1.0f - Mth.clamp(time / (float) length, 0.0f, 1.0f);
        return 1.0f - left * left * left;
    }

    /** @param reach how far the band may go from the middle to each side */
    static void render(Canvas c, MatchHudLayout at, int reach) {
        long now = System.currentTimeMillis();
        long time = now - since;
        int strength = leaving == 0L ? 255 : (int) Math.clamp(255L - 255L * (now - leaving) / FADE_MS, 0L, 255L);
        band(c, at, reach, eased(time, OPEN_MS), strength);
        if (best != null && time > CARD_AFTER_MS && at.result.h() > at.resultHead) card(c, at, eased(time - CARD_AFTER_MS, CARD_MS), strength);
        c.opacity(255);
    }

    private static void band(Canvas c, MatchHudLayout at, int reach, float open, int strength) {
        Rect r = at.result;
        int middle = r.x() + r.w() / 2;
        int half = Math.round(reach * open);
        c.opacity(strength);
        ribbon(c, middle, half, r.y(), at.resultHead, at.scale.px(2, 1), color, 0xDB0C0E11);

        c.opacity(Math.round(strength * open));
        int large = at.scale.text(52);
        int small = at.scale.text(21);
        int room = 2 * reach * 9 / 10;
        int lower = Math.max(at.scale.px(30), Scale.line(small));
        int below = r.y() + at.resultHead - at.scale.px(12, 3) - lower / 2;
        c.centered(TITLE, middle, (r.y() + at.scale.px(8, 2) + below - lower / 2) / 2, large, room, color, true);
        int gap = at.scale.px(10, 4);
        int icon = at.scale.px(22, 12);
        Shape sign = REASON_ICON[reason];
        int side = SIDE.empty() ? 0 : SIDE.full(small) + gap + DOT.full(small) + gap;
        int why = sign == null ? 0 : icon + gap + WHY.full(small);
        if (sign == null) side = SIDE.full(small);
        int x = middle - Math.min(room, side + why) / 2;
        if (!SIDE.empty()) {
            x += c.text(SIDE, x, below, small, room, HudStyle.SIDE[winner], true) + gap;
            if (sign != null) x += c.text(DOT, x, below, small, room, HudStyle.DIM, true) + gap;
        }
        if (sign != null) {
            c.icon(sign, x, below - icon / 2, icon, 2, HudStyle.TEXT);
            c.text(WHY, x + icon + gap, below, small, room, HudStyle.TEXT, true);
        }
    }

    /** A dark band that fades to both sides, with light in the middle and a line at both edges. */
    static void ribbon(Canvas c, int middle, int half, int y, int height, int line, int color, int back) {
        int solid = half * 52 / 100;
        int clear = back & 0xFFFFFF;
        c.across(new Rect(middle - half, y, half - solid, height), clear, back);
        c.fill(middle - solid, y, 2 * solid, height, back);
        c.across(new Rect(middle + solid, y, half - solid, height), back, clear);
        c.glow(new Rect(middle - half, y, 2 * half, height), HudStyle.fade(color, 64));
        int edge = half * 85 / 100;
        for (int i = 0; i < 2; i++) {
            int at = i == 0 ? y : y + height - line;
            c.across(new Rect(middle - edge, at, edge, line), color & 0xFFFFFF, color);
            c.across(new Rect(middle, at, edge, line), color, color & 0xFFFFFF);
        }
    }

    private static void card(Canvas c, MatchHudLayout at, float open, int strength) {
        int top = at.result.y() + at.resultHead + at.resultGap;
        Rect r = new Rect(at.result.x(), top - Math.round((1.0f - open) * at.scale.px(24, 8)), at.result.w(), at.result.bottom() - top);
        c.opacity(Math.round(strength * open));
        int side = HudStyle.SIDE[Math.min(best.side(), NOBODY)];
        int edge = at.scale.px(4, 2);
        c.round(r, at.scale.px(5, 2), 0xDB121417);
        c.fill(r.x(), r.y(), edge, r.h(), side);
        int pad = at.scale.px(12, 4);
        int face = r.h() - 2 * pad;
        CsgoWatchHud.head(c, at, best.id(), best.name(), best.side(), new Rect(r.x() + edge + pad, r.y() + pad, face, face));

        int small = at.scale.text(16);
        int large = at.scale.text(27);
        int told = at.scale.text(18);
        int gap = at.scale.px(16, 6);
        int middle = r.y() + r.h() / 2;
        Shape shape = bestIcon != null ? bestIcon : bestWeapon.isEmpty() ? null : Icons.of(bestWeapon);
        int gunHeight = shape instanceof Shape.Icon ? at.scale.px(34, 15) : at.scale.px(30, 14);
        int gunWidth = shape == null ? 0 : shape instanceof Shape.Icon ? gunHeight : at.scale.px(104, 48);
        int right = r.right() - at.scale.px(20, 6);
        int column = Math.max(gunWidth, DID.full(told));
        int split = shape == null ? middle : middle - (gunHeight + Scale.line(told)) / 2 + gunHeight;
        if (shape != null) c.shape(shape, new Rect(right - gunWidth, split - gunHeight, gunWidth, gunHeight), 0, 1.0f, HudStyle.TEXT);
        c.right(DID, right, shape == null ? middle : split + Scale.line(told) / 2, told, column, HudStyle.TEXT, false);

        int x = r.x() + edge + pad + face + gap;
        int room = right - column - gap - x;
        int star = at.scale.px(17, 10);
        int upper = middle - Scale.line(large) / 2;
        c.icon(Icons.STAR, x, upper - star / 2, star, 0, HudStyle.T);
        c.text(LABEL, x + star + at.scale.px(6, 3), upper, small, room, HudStyle.MUTED, false);
        c.text(NAME, x, middle + Scale.line(small) / 2, large, room, side, false);
    }
}
