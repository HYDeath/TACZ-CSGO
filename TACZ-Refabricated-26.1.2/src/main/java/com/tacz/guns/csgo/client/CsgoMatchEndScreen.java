package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import com.tacz.guns.network.message.ServerMessageCsgoKill.Person;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.ArrayList;
import java.util.List;

/** The end of a match: who won, the best players in a row, and what the player did. */
public final class CsgoMatchEndScreen extends CsgoPage {
    /**
     * @param title  a number of {@link #TITLES}
     * @param entity the number of the player's entity, -1 for somebody who left, or {@link #UNKNOWN}
     */
    public record Honor(Person player, int title, int value, int entity) {
        public static final int UNKNOWN = Mannequin.UNKNOWN;
    }

    public record Own(int kills, int deaths, int assists, int headshots, int damage, long reward, long stake) {}

    /**
     * @param winner  0 for the terrorists, 1 for the counter-terrorists, 2 for a draw
     * @param viewer  the side of this player, 2 for somebody who only watched
     * @param seconds until everybody leaves the field, 0 when that happens at once
     * @param honors  the best player first
     * @param perRound whether damage is that of a round, not of the whole match
     * @param own     null for somebody who only watched
     */
    public record Result(int winner, int viewer, int terrorists, int counterTerrorists, int seconds, List<Honor> honors,
                         boolean perRound, Own own) {}

    private static final int NOBODY = 2;
    /** In the order of the wire. */
    private static final String[] TITLES = {"本场最佳", "伤害最高", "爆头最多", "助攻最多", "死亡最少", "回合最佳最多", ""};
    private static final int DAMAGE = 1;
    private static final int KILLS = 6;
    /** How large a body of the row is, from the middle outwards. */
    private static final float[] BODY = {424, 382, 382, 352, 352};
    private static final int COLUMN = 270;
    /** So many stand where there is no room for all. */
    private static final int FEW = 3;
    private static final long WITHOUT_TIME_MS = 10_000L;
    private static final long FADE_MS = 250L;
    /** Somebody who still shoots does not mean to close it. */
    private static final long CLICK_AFTER_MS = 1_000L;

    private static Result last;
    private static long since;
    private static boolean closed;

    private final Result result;
    private final Mannequin[] bodies;
    private final Line title = new Line().spaced(0.27f);
    private long openedAt;
    private boolean writes;

    private CsgoMatchEndScreen(Result result) {
        super("比赛结束");
        this.result = result;
        this.bodies = new Mannequin[result.honors.size()];
        for (int i = 0; i < bodies.length; i++) {
            Honor honor = result.honors.get(i);
            bodies[i] = new Mannequin(honor.player.id(), honor.player.name(), honor.entity);
        }
        boolean draw = result.winner >= NOBODY;
        title.set(draw ? "平局" : result.viewer >= NOBODY ? CsgoResultPanel.SIDE_NAME[result.winner] + "获胜" : result.winner == result.viewer ? "胜利" : "失败");
    }

    /** From the server. The page opens as soon as nothing else is open that the player uses. */
    public static void show(Result value) {
        last = value;
        since = System.currentTimeMillis();
        closed = false;
        CsgoResultPanel.clear();
    }

    public static void clear() {
        last = null;
        closed = true;
        Mannequin.forget();
    }

    /** The player is off the field. A result without a countdown is meant to be read after that. */
    public static void leftField() {
        if (last != null && last.seconds > 0) last = null;
    }

    private static long left() {
        return last == null ? 0L : since + (last.seconds > 0 ? last.seconds * 1_000L : WITHOUT_TIME_MS) - System.currentTimeMillis();
    }

    /** Once per tick. */
    public static void tick(Minecraft client) {
        if (client.player != null && client.level != null && client.player.tickCount % 20 == 0) Mannequin.remember(client, CsgoMatchHudState.matchActive());
        var open = TaczClientAccess.screen(client);
        if (last == null) {
            if (open instanceof CsgoMatchEndScreen) TaczClientAccess.setScreen(client, null);
            return;
        }
        if (left() <= 0L || client.player == null) {
            last = null;
            if (open instanceof CsgoMatchEndScreen) TaczClientAccess.setScreen(client, null);
        } else if (!closed && (open == null || open instanceof CsgoPage && !(open instanceof CsgoMatchEndScreen page && page.result == last))) {
            TaczClientAccess.setScreen(client, new CsgoMatchEndScreen(last));
        }
    }

    @Override
    String refreshes() { return null; }

    @Override
    boolean toasts() { return false; }

    @Override
    public void onClose() {
        closed = true;
        super.onClose();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (System.currentTimeMillis() - since > CLICK_AFTER_MS) onClose();
        return true;
    }

    /** Writing a last word does not need the page closed for good: it comes back after the chat. */
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (minecraft.options.keyChat.matches(event)) {
            // Not now: the letter of the key comes after this and would be the first of the message.
            writes = true;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void tick() {
        super.tick();
        if (!writes) return;
        writes = false;
        TaczClientAccess.setScreen(minecraft, new ChatScreen("", false));
    }

    @Override
    void draw() {
        // Larger than the window there is nothing to gain.
        pane.scale(Scale.of(pane.width, pane.height, Math.min(1.0f, RenderConfig.CS2_HUD_SIZE.get().floatValue())));
        long now = System.currentTimeMillis();
        if (openedAt == 0L) openedAt = now;
        int strength = (int) Math.clamp(255L * (now - openedAt + 1) / FADE_MS, 0L, 255L);
        Canvas c = pane.canvas();
        int margin = pane.px(24, 4);
        int middle = pane.width / 2;

        // From the lower edge upwards; what is left is for the players.
        int hint = pane.text(19);
        int rowText = pane.text(21);
        int rowHeight = Math.max(pane.px(72), Scale.line(pane.text(24)) + 2 * pane.px(8, 3));
        int most = pane.width - 2 * margin;
        int titleSize = pane.text(18);
        int nameSize = pane.text(26);
        int count = bodies.length;
        int gap = pane.px(16, 4);
        int needed = needed(titleSize, nameSize);
        if (count > FEW && (most - (count - 1) * gap) / count < needed) count = FEW;
        int column = count == 0 ? 0 : Math.min(Math.max(pane.px(COLUMN), needed), (most - (count - 1) * gap) / count);
        int width = Math.clamp(5 * pane.px(COLUMN) + 4 * gap, Math.min(most, count * column + (count - 1) * gap), most);
        List<List<Cell>> lines = result.own == null ? List.of() : cells(width, rowText);
        int rowsHeight = lines.size() * rowHeight - (lines.size() > 1 ? (lines.size() - 1) * (rowHeight - Scale.line(rowText) - pane.px(4, 1)) : 0);
        int cardHeight = count == 0 ? 0 : Math.max(pane.px(122), pane.px(4, 2) + 2 * Scale.line(titleSize) + Scale.line(nameSize) + pane.px(16, 4));
        int bandTop = pane.px(56, 4);
        int bandTitle = Math.max(pane.px(110), Scale.line(pane.text(88)));
        int bandHeight = pane.px(4, 1) + bandTitle + Math.max(pane.px(72), Scale.line(pane.text(56))) + pane.px(20, 4);
        int hintTop = pane.height - pane.px(70, 5) - Scale.line(hint);
        int ownTop = hintTop - pane.px(22, 4) - rowsHeight;
        int cardTop = ownTop - pane.px(26, 5) - cardHeight;
        int body = count == 0 ? 0 : Math.min(Math.min(pane.px(BODY[0]), Math.round(column * BODY[0] / COLUMN)), cardTop - bandTop - bandHeight - pane.px(8, 2));
        // A high window has more than it needs: everything moves to the middle.
        int spare = Math.max(0, cardTop - bandTop - bandHeight - body - pane.px(60, 8)) / 2;
        bandTop += spare;
        hintTop -= spare;
        ownTop -= spare;
        cardTop -= spare;

        c.opacity(strength);
        band(c, middle, bandTop, bandHeight, bandTitle);
        if (count > 0) {
            if (body >= pane.px(60, 40)) c.glow(new Rect(middle - pane.px(840), cardTop - pane.px(34), 2 * pane.px(840), pane.px(90)), 0x9E000000);
            int left = middle - (count * column + (count - 1) * gap) / 2;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < count; i++) {
                    int x = left + place(i, count) * (column + gap);
                    if (pass == 1) card(c, result.honors.get(i), i == 0, new Rect(x, cardTop, column, cardHeight), titleSize, nameSize);
                    else if (body >= pane.px(60, 40)) body(c, i, x, column, cardTop, Math.round(body * BODY[Math.min(i, 4)] / BODY[0]));
                }
            }
        }
        if (!lines.isEmpty()) own(c, lines, new Rect(middle - width / 2, ownTop, width, rowsHeight), rowText, rowHeight);
        String key = "按 Esc 提前关闭";
        long seconds = Math.ceilDiv(Math.max(0L, left()), 1_000L);
        String text = result.seconds == 0 ? "按 Esc 关闭" : seconds + " 秒后离开，恢复你的背包 · " + key;
        pane.centered(text, new Rect(margin, hintTop, most, Scale.line(hint)), hint, HudStyle.MUTED);
        c.opacity(255);
    }

    /** How wide a column must be for every name and what is below it. */
    private int needed(int titleSize, int nameSize) {
        int widest = 0;
        for (Honor honor : result.honors) {
            widest = Math.max(widest, Math.max(pane.textWidth(honor.player.name(), nameSize), pane.textWidth(told(honor), titleSize)));
        }
        widest = Math.max(widest, pane.px(19, 11) + pane.px(6, 3) + pane.textWidth(TITLES[0], titleSize));
        return widest + 4 * pane.px(8, 3);
    }

    /** The best one stands in the middle, the others in turn at the left and at the right. */
    static int place(int index, int count) {
        int middle = count / 2;
        return index == 0 ? middle : index % 2 == 1 ? middle - (index + 1) / 2 : middle + index / 2;
    }

    private void band(Canvas c, int middle, int y, int height, int titleHeight) {
        int color = result.winner >= NOBODY ? HudStyle.TEXT : result.viewer < NOBODY && result.viewer != result.winner ? HudStyle.LOST : HudStyle.SIDE[result.winner];
        CsgoResultPanel.ribbon(c, middle, pane.width / 2, y, height, pane.px(2, 1), color, 0xD10C0E11);
        int large = pane.text(88);
        int top = y + pane.px(4, 1);
        c.centered(title, middle, top + titleHeight / 2, large, pane.width * 9 / 10, color, true);
        // The counter-terrorists are always at the left.
        int row = top + titleHeight + Math.max(pane.px(72), Scale.line(pane.text(56))) / 2;
        int digits = pane.text(56);
        int name = pane.text(26);
        int number = Math.max(pane.px(104), Math.max(pane.textWidth(String.valueOf(result.terrorists), digits), pane.textWidth(String.valueOf(result.counterTerrorists), digits)) + pane.px(20, 8));
        int colon = Math.max(pane.px(14), pane.textWidth(":", pane.text(38)));
        pane.centered(":", new Rect(middle - colon, row - digits / 2, 2 * colon, digits), pane.text(38), HudStyle.DIM);
        for (int side = 0; side < 2; side++) {
            int away = side == 1 ? -1 : 1;
            int score = side == 1 ? result.counterTerrorists : result.terrorists;
            int center = middle + away * (colon / 2 + number / 2);
            pane.centered(String.valueOf(score), new Rect(center - number / 2, row - digits / 2, number, digits), digits, HudStyle.SIDE[side]);
            int edge = middle + away * (colon / 2 + number + pane.px(8, 2));
            if (side == 1) pane.right(CsgoResultPanel.SIDE_NAME[side], edge, row, name, middle, HudStyle.SIDE[side]);
            else pane.text(CsgoResultPanel.SIDE_NAME[side], edge, row, name, middle, HudStyle.SIDE[side]);
        }
    }

    private void body(Canvas c, int index, int x, int width, int floor, int height) {
        int color = HudStyle.SIDE[Math.min(result.honors.get(index).player.side(), NOBODY)];
        int light = height + pane.px(20, 4);
        c.down(new Rect(x, floor - light, width, light), color & 0xFFFFFF, HudStyle.fade(color, index == 0 ? 0x3D : 0x1C));
        bodies[index].stand(c.graphics(), new Rect(x, floor - light, width, light), gui(), height);
    }

    private void card(Canvas c, Honor honor, boolean best, Rect r, int titleSize, int nameSize) {
        boolean me = honor.player.id().equals(minecraft.player.getUUID());
        int color = HudStyle.SIDE[Math.min(honor.player.side(), NOBODY)];
        int edge = pane.px(4, 2);
        c.round(r, pane.px(5, 2), Canvas.BOTTOM, 0xE0121417);
        c.fill(r.x(), r.y(), r.w(), edge, best || me ? color : HudStyle.fade(color, 115));
        int middle = r.x() + r.w() / 2;
        int room = r.w() - 2 * pane.px(8, 3);
        int step = (r.h() - edge - 2 * Scale.line(titleSize) - Scale.line(nameSize)) / 4;
        int y = r.y() + edge + step + Scale.line(titleSize) / 2;
        String title = TITLES[Math.clamp(honor.title, 0, TITLES.length - 1)];
        int star = best ? pane.px(19, 11) : 0;
        int space = best ? pane.px(6, 3) : 0;
        int width = Math.min(room - star - space, pane.textWidth(title, titleSize));
        int x = middle - (star + space + width) / 2;
        if (best) c.icon(Icons.STAR, x, y - star / 2, star, 0, HudStyle.T);
        pane.text(title, x + star + space, y, titleSize, width, best ? HudStyle.T : HudStyle.MUTED);
        y += (Scale.line(titleSize) + Scale.line(nameSize)) / 2 + step;
        pane.centered(honor.player.name(), new Rect(r.x() + (r.w() - room) / 2, y - nameSize / 2, room, nameSize), nameSize, me ? HudStyle.WHITE : color);
        y += (Scale.line(titleSize) + Scale.line(nameSize)) / 2 + step;
        pane.centered(told(honor), new Rect(r.x() + (r.w() - room) / 2, y - titleSize / 2, room, titleSize), titleSize, HudStyle.TEXT);
    }

    private String told(Honor honor) {
        return switch (honor.title) {
            case 0, KILLS -> "击杀 " + honor.value + " 人";
            case DAMAGE -> result.perRound ? "每局 " + honor.value : "共 " + honor.value;
            default -> honor.value + " 次";
        };
    }

    private record Cell(String label, String value, int color, int width) {}

    /** What the player did, in as many lines as it needs. The first cell is the head with its text. */
    private List<List<Cell>> cells(int width, int size) {
        Own own = result.own;
        List<Cell> all = new ArrayList<>();
        cell(all, "我的战绩", "", 0, size);
        cell(all, "击杀 / 死亡 / 助攻", own.kills + " / " + own.deaths + " / " + own.assists, HudStyle.WHITE, size);
        cell(all, "爆头率", (own.kills == 0 ? 0 : Math.round(100.0f * own.headshots / own.kills)) + "%", HudStyle.WHITE, size);
        cell(all, result.perRound ? "每局伤害" : "总伤害", String.valueOf(own.damage), HudStyle.WHITE, size);
        if (own.reward > 0) cell(all, "官方奖励", "+" + own.reward, HudStyle.T, size);
        if (own.stake != 0) cell(all, "押注", (own.stake > 0 ? "+" : "") + own.stake, own.stake > 0 ? HudStyle.T : HudStyle.LOST, size);
        List<List<Cell>> lines = new ArrayList<>();
        int room = width - 2 * pane.px(26, 6);
        int used = 0;
        for (Cell cell : all) {
            if (lines.isEmpty() || used + cell.width > room) {
                lines.add(new ArrayList<>());
                used = 0;
            }
            lines.getLast().add(cell);
            used += cell.width + pane.px(24, 10);
        }
        return lines;
    }

    private void cell(List<Cell> to, String label, String value, int color, int size) {
        int width = pane.textWidth(label, size) + (value.isEmpty() ? pane.px(54, 24) : pane.px(8, 4) + pane.textWidth(value, pane.text(24)));
        to.add(new Cell(label, value, color, width));
    }

    private void own(Canvas c, List<List<Cell>> lines, Rect r, int size, int rowHeight) {
        c.round(r, pane.px(5, 2), 0xE0121417);
        int pad = pane.px(26, 6);
        int face = pane.px(40, 18);
        int number = pane.text(24);
        int step = lines.size() < 2 ? 0 : (r.h() - rowHeight) / (lines.size() - 1);
        for (int i = 0; i < lines.size(); i++) {
            List<Cell> line = lines.get(i);
            int y = r.y() + rowHeight / 2 + i * step;
            int free = r.w() - 2 * pad - line.stream().mapToInt(Cell::width).sum();
            // One line is filled; several look better when they are not pulled apart.
            int between = line.size() < 2 ? 0 : lines.size() == 1 ? free / (line.size() - 1) : Math.min(free / (line.size() - 1), pane.px(110, 30));
            int x = r.x() + pad;
            for (Cell cell : line) {
                if (cell.value.isEmpty()) {
                    var self = minecraft.player;
                    c.face(CsgoMatchHudOverlay.skinOf(self.getUUID(), self.getGameProfile().name()), x, y - face / 2, face, HudStyle.WHITE);
                    pane.text(cell.label, x + pane.px(54, 24), y, size, cell.width, HudStyle.WHITE);
                } else {
                    int label = pane.text(cell.label, x, y, size, cell.width, HudStyle.MUTED);
                    pane.text(cell.value, x + label + pane.px(8, 4), y, number, cell.width, cell.color);
                }
                x += cell.width + between;
            }
        }
    }
}
