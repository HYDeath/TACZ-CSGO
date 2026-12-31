package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.csgo.client.CsgoRoomState.Room;
import com.tacz.guns.csgo.client.CsgoRoomState.Rule;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Pane.Look;
import com.tacz.guns.csgo.client.hud.Rect;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The rules of a room or a map, in groups. The server says what each rule is, its limits and what CS2 has;
 * a change is a request, and what comes back is what is shown.
 */
public final class CsgoRulesScreen extends CsgoPanelScreen {
    /** How long a click counts more than what the server says: older answers may still be on the way. */
    private static final long PENDING_NS = 1_500_000_000L;

    private final boolean fromLobby;
    private final String scope;
    private String pendingKey = "";
    private int pendingValue;
    private long pendingSince;

    private CsgoRulesScreen(String scope, boolean fromLobby) {
        super(scope.startsWith("map:") ? "地图规则" : "房间规则");
        this.scope = scope;
        this.fromLobby = fromLobby;
    }

    /** Opened by the server, after {@link CsgoRoomState} has the rules. */
    public static void open() {
        Minecraft client = Minecraft.getInstance();
        Room room = CsgoRoomState.room();
        // Asked for twice: the screen is there already, and closing it would tell the server that nobody looks.
        if (room != null && !(TaczClientAccess.screen(client) instanceof CsgoRulesScreen shown && shown.scope.equals(room.scope()))) {
            TaczClientAccess.setScreen(client, new CsgoRulesScreen(room.scope(), TaczClientAccess.screen(client) instanceof CsgoPanelScreen));
        }
    }

    /** The rules this screen is about; null when the player has left the room meanwhile. */
    private Room room() {
        Room room = CsgoRoomState.room();
        return room != null && room.scope().equals(scope) ? room : null;
    }

    private void send(String action, String rest) { request(action, scope + rest); }

    @Override
    public void removed() {
        send("rules_close", "");
        super.removed();
    }

    @Override
    public void onClose() {
        Room room = room();
        boolean map = scope.startsWith("map:");
        TaczClientAccess.setScreen(minecraft, fromLobby && (map || room != null) ? map ? new CsgoAdminScreen() : new CsgoLobbyScreen() : null);
    }

    @Override
    String refreshes() { return scope.startsWith("map:") ? null : "lobby"; }

    @Override
    List<String> path() {
        Room room = room();
        return List.of(scope.startsWith("map:") ? "管理" : "作战大厅", room == null ? "" : room.title(), "规则");
    }

    @Override
    void drawHeader() {}

    @Override
    void draw(Rect body) {
        Room room = room();
        Act back = new Act("返回", Look.DARK, true, this::onClose);
        if (room == null) {
            foot(List.of(), back);
            pane.text("你已经不在这个房间里。", body.x(), body.y() + pane.px(20), pane.text(22), body.w(), HudStyle.MUTED);
            return;
        }
        int bottom = foot(room.editable() ? List.of(new Act("全部恢复默认", Look.DANGER, room.rules().stream().anyMatch(Rule::own), () -> {
            pendingKey = "";
            send("rules_reset_all", "");
        })) : List.of(), back);

        // What holds for the whole page, in one line above the groups.
        int size = pane.text(20);
        int y = body.y() + pane.px(14);
        long changed = room.rules().stream().filter(Rule::changed).count();
        String count = changed == 0 ? "全部和 CS2 一样" : "和 CS2 不同：" + changed + " 条";
        pane.right(count, body.right(), y, size, body.w() / 2, changed == 0 ? HudStyle.MUTED : HudStyle.T);
        pane.text(room.note(), body.x(), y, size, body.w() - pane.textWidth(count, size) - pane.px(20), HudStyle.MUTED);
        int top = body.y() + pane.px(44, 22);

        Map<String, List<Rule>> groups = new LinkedHashMap<>();
        for (Rule rule : room.rules()) groups.computeIfAbsent(rule.group(), key -> new ArrayList<>()).add(rule);
        Rect view = new Rect(body.x(), top, body.w(), bottom - top);
        // Two columns as soon as both have room for a name and its buttons.
        int columns = body.w() >= 2 * pane.px(640) ? 2 : 1;
        int gap = pane.px(18, 6);
        int content = groups(room, groups, view, columns, gap, false);
        Rect at = pane.beginScroll("rules", view, content);
        groups(room, groups, at, columns, gap, true);
        pane.endScroll();
    }

    private int high() { return pane.px(60, 24); }

    /** Every group is a panel and goes into the shorter column. Without {@code draw} it only measures. @return the height of all */
    private int groups(Room room, Map<String, List<Rule>> groups, Rect at, int columns, int gap, boolean draw) {
        int width = (at.w() - (columns - 1) * gap) / columns;
        int[] y = new int[columns];
        int head = pane.px(76) + pane.px(14, 5);
        for (Map.Entry<String, List<Rule>> group : groups.entrySet()) {
            // Whether one may join later is no rule of a map but of the room.
            boolean joining = group.getKey().equals("玩家") && !room.isMap();
            int h = head + (group.getValue().size() + (joining ? 1 : 0)) * high();
            int column = columns == 2 && y[1] < y[0] ? 1 : 0;
            Rect r = new Rect(at.x() + column * (width + gap), at.y() + y[column], width, h);
            y[column] += h + gap;
            if (!draw) continue;
            long changed = group.getValue().stream().filter(Rule::changed).count();
            Rect inner = panel(r, group.getKey(), changed == 0 ? "" : changed + " 条不同");
            int row = r.y() + pane.px(70);
            for (Rule rule : group.getValue()) {
                rule(room, rule, new Rect(inner.x(), row, inner.w(), high()));
                row += high();
            }
            if (joining) midJoin(room, new Rect(inner.x(), row, inner.w(), high()));
        }
        return Math.max(y[0], columns == 2 ? y[1] : 0) - gap;
    }

    private void rule(Room room, Rule rule, Rect r) {
        if (rule.key().equals(pendingKey) && System.nanoTime() - pendingSince < PENDING_NS) rule = rule.with(pendingValue, true);
        Rule shown = rule;
        int size = pane.text(21);
        int middle = r.y() + r.h() / 2;
        line(r.x(), r.y(), r.w());
        if (pane.hovered(r)) pane.canvas().fill(r.x(), r.y() + 1, r.w(), r.h() - 1, 0x12FFFFFF);
        if (rule.changed()) pane.canvas().fill(r.x() - pane.px(14, 5), r.y() + pane.px(12, 4), pane.px(3, 2), r.h() - 2 * pane.px(12, 4), HudStyle.T);
        int right = r.right();
        int ink = rule.changed() ? HudStyle.T : HudStyle.TEXT;
        if (room.editable()) {
            pane.naming(rule.label() + " ");
            int edge = pane.px(44, 18);
            int y = middle - edge / 2;
            int gap = pane.px(6, 2);
            Rect reset = new Rect(right - edge, y, edge, edge);
            if (rule.own()) {
                pane.button(reset, "", size, Look.NORMAL, true, () -> {
                    pendingKey = "";
                    send("rule_reset", "|" + shown.key());
                });
                int icon = edge / 2;
                pane.canvas().icon(Icons.UNDO, reset.x() + (edge - icon) / 2, reset.y() + (edge - icon) / 2, icon, 0, HudStyle.TEXT);
                pane.tip(reset, "恢复默认");
            }
            right -= edge + pane.px(10, 4);
            pane.button(new Rect(right - edge, y, edge, edge), rule.choice() ? "›" : "+", pane.text(32), Look.NORMAL,
                    rule.choice() || rule.value() < rule.max(), () -> change(shown, true));
            right -= edge + gap;
            // As wide as the longest value, so that the arrows stand below each other.
            int w = Math.max(pane.px(178), pane.textWidth("冲击波，不穿墙", size) + pane.px(16, 6));
            Rect value = new Rect(right - w, y, w, edge);
            pane.canvas().round(value, pane.px(4, 2), 0x66000000);
            pane.centered(rule.text(rule.value()), value, size, ink);
            right -= w + gap;
            pane.button(new Rect(right - edge, y, edge, edge), rule.choice() ? "‹" : "−", pane.text(32), Look.NORMAL,
                    rule.choice() || rule.value() > rule.min(), () -> change(shown, false));
            right -= edge;
            pane.naming("");
        } else {
            String value = rule.text(rule.value());
            pane.right(value, right, middle, size, r.w() / 2, ink);
            right -= Math.min(r.w() / 2, pane.textWidth(value, size));
        }
        right -= pane.px(14, 5);
        int label = pane.text(rule.label(), r.x(), middle, size, right - r.x(), HudStyle.TEXT) + pane.px(12, 5);
        String standard = "CS2 " + rule.text(rule.standard());
        if (rule.changed() && pane.textWidth(standard, pane.text(16)) <= right - r.x() - label) {
            pane.text(standard, r.x() + label, middle, pane.text(16), right - r.x() - label, HudStyle.DIM);
        }
        pane.tip(new Rect(r.x(), r.y(), right - r.x(), r.h()), rule.hint() + "（CS2：" + rule.text(rule.standard()) + "）"
                + (rule.changed() && !rule.own() ? "，来自服务器配置" : ""));
    }

    private void change(Rule rule, boolean up) {
        pendingKey = rule.key();
        pendingValue = rule.next(up, TaczKeys.keyDown("key.keyboard.left.shift"));
        pendingSince = System.nanoTime();
        send("rule_set", "|" + pendingKey + "|" + pendingValue);
    }

    private void midJoin(Room room, Rect r) {
        int size = pane.text(21);
        int middle = r.y() + r.h() / 2;
        line(r.x(), r.y(), r.w());
        String value = room.midJoin() ? "开" : "关";
        if (room.editable()) {
            pane.naming("比赛中途加入 ");
            int h = pane.px(44, 18);
            int w = pane.px(120, 48);
            pane.button(new Rect(r.right() - pane.px(44, 18) - pane.px(10, 4) - w, middle - h / 2, w, h), value, size, Look.NORMAL, !room.midJoinFixed(),
                    () -> send("rule_midjoin", "||" + (room.midJoin() ? "0" : "1")));
            pane.naming("");
        } else {
            pane.right(value, r.right(), middle, size, r.w() / 2, HudStyle.TEXT);
        }
        pane.text("比赛中途加入", r.x(), middle, size, r.w() / 2, HudStyle.TEXT);
        pane.tip(r, room.midJoinFixed() ? "押注房间不能中途加入" : "比赛开始后还能不能进来补位");
    }
}
