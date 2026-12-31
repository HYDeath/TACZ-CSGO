package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.csgo.client.CsgoBuyClientState.RoomEntry;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Pane.Look;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.TextBox;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Maps, their points and rules, and the rooms that run now. */
public final class CsgoAdminScreen extends CsgoPanelScreen {
    /** The name, what the server calls it, and how its state stands in the list of what is saved. */
    private static final String[][] POINTS = {{"T 出生点", "T_SPAWN", "T"}, {"CT 出生点", "CT_SPAWN", "CT"}, {"A 包点", "A", "A"}, {"B 包点", "B", "B"},
            {"C4 重置点", "BOMB_RESET", "RESET"}, {"观战点", "SPECTATOR", "SPEC"}, {"边界点 1", "BOUNDS_1", "边界"}, {"边界点 2", "BOUNDS_2", "边界"}};
    private static final Pattern SAVED = Pattern.compile("(?:^|[ |])(T|CT|A|B|RESET|SPEC|边界)(?:×(\\d+)|([✓✔✗✘]))");
    private static final String[] HELP = {
            "点一个点位后界面会关上：点一下方块，再在聊天栏输入「确认」保存。",
            "重新编辑时第一次保存出生点会换掉旧的，之后再存就是追加。出生点周围就是购买区。",
            "时间、金钱、友伤等在「规则」里改，这张地图上新开的房间都从那里开始。"};

    private boolean requested;
    private boolean editing;
    private boolean publishedConsumed;
    /** The buttons that ask before something is lost. */
    private final CsgoConfirm confirm = new CsgoConfirm();
    /** The click that is being handled was on one of them. */
    private boolean asking;
    private TextBox mapId;

    public CsgoAdminScreen() { super("管理"); }

    @Override
    protected void init() {
        if (mapId == null) {
            mapId = new TextBox("地图 ID", 64);
            mapId.setResponder(value -> CsgoBuyClientState.setAdminDraftArenaId(sanitizeMapId(value)));
        }
        if (!requested) {
            requested = true;
            request("admin");
        }
        restoreEditor();
    }

    @Override
    public void rebuild() { restoreEditor(); }

    @Override
    String refreshes() { return "admin"; }

    @Override
    List<String> path() { return editing ? List.of("管理", "地图", mapId.getValue().isBlank() ? "新地图" : mapId.getValue()) : List.of("管理", "地图和房间"); }

    /** A click anywhere else takes the question back. */
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        asking = false;
        boolean used = super.mouseClicked(event, doubleClick);
        if (!asking) confirm.reset();
        return used;
    }

    @Override
    void drawHeader() {
        header("大厅", true, () -> TaczClientAccess.setScreen(minecraft, new CsgoLobbyScreen()));
        header("刷新", true, () -> request("admin"));
    }

    private void edit(String id) {
        mapId.setValue(id);
        CsgoBuyClientState.setAdminDraftArenaId(id);
        CsgoBuyClientState.setAdminEditorOpen(true);
        editing = true;
        request("admin_begin_draft", id);
    }

    @Override
    void draw(Rect body) {
        if (!CsgoBuyClientState.isAdmin()) {
            pane.text("你没有管理权限（csgo.admin）。", body.x(), body.y() + pane.px(20), pane.text(22), body.w(), HudStyle.WARN);
        } else if (editing) {
            drawEditor(body);
        } else {
            drawLists(body);
        }
    }

    // ── Maps and rooms ──

    private void drawLists(Rect body) {
        int bottom = foot(List.of(), new Act("创建地图", Look.GO, true, () -> edit(CsgoBuyClientState.adminDraftArenaId().isBlank()
                ? suggestedArenaId() : CsgoBuyClientState.adminDraftArenaId())));
        List<RoomEntry> maps = CsgoBuyClientState.rooms().stream().filter(RoomEntry::isTemplate).toList();
        List<RoomEntry> rooms = CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate()).toList();
        // Who is asked about stays the same button only while the rows do.
        List<String> shown = CsgoBuyClientState.rooms().stream().map(room -> room.id() + (room.isTemplate() ? " " + room.state() : "")).toList();
        confirm.keep(shown);
        int gap = pane.px(18, 6);
        int h = bottom - body.y();
        int half = narrow ? body.w() : (body.w() - gap) / 2;
        Rect first = new Rect(body.x(), body.y(), half, narrow ? (h - gap) * 11 / 20 : h);
        Rect second = narrow ? new Rect(body.x(), first.bottom() + gap, half, h - first.h() - gap) : new Rect(first.right() + gap, body.y(), half, h);

        Rect inner = panel(first, "地图", maps.isEmpty() ? "" : maps.size() + " 张");
        if (maps.isEmpty()) empty(inner, "还没有地图。点「创建地图」，存好点位以后必须点「发布」。");
        Rect at = pane.beginScroll("maps", inner, height(maps.size()));
        for (int i = 0; i < maps.size(); i++) {
            RoomEntry map = maps.get(i);
            boolean draft = "MAP_DRAFT".equals(map.state());
            List<Act> acts = draft
                    ? List.of(new Act("编辑", Look.NORMAL, true, () -> edit(map.id())), twice("删除", "admin_delete_map", map.id(), shown))
                    : List.of(new Act("规则", Look.NORMAL, true, () -> request("admin_map_rules", map.id())),
                            new Act("编辑", Look.NORMAL, true, () -> edit(map.id())),
                            new Act("雷达", Look.NORMAL, true, () -> TaczClientAccess.setScreen(minecraft, new CsgoMapRadarScreen(map.id()))),
                            new Act("A 点", Look.NORMAL, true, () -> capture(map.id(), "A")),
                            new Act("B 点", Look.NORMAL, true, () -> capture(map.id(), "B")), twice("删除", "admin_delete_map", map.id(), shown));
            card(place(at, i), draft ? HudStyle.T : HudStyle.CT, map.id(), (draft ? "草稿，还没发布" : "已发布") + " · 世界 " + map.map(), acts);
        }
        pane.endScroll();

        inner = panel(second, "房间", rooms.isEmpty() ? "" : rooms.size() + " 个");
        if (rooms.isEmpty()) empty(inner, "现在没有房间。");
        at = pane.beginScroll("rooms", inner, height(rooms.size()));
        for (int i = 0; i < rooms.size(); i++) {
            RoomEntry room = rooms.get(i);
            card(place(at, i), room.joinable() ? HudStyle.READY : FAINT, room.name(),
                    room.map() + " · " + CsgoLobbyScreen.state(room.state()) + " · " + room.players() + " / " + room.maxPlayers() + " 人",
                    List.of(new Act("开始", Look.NORMAL, "LOBBY".equals(room.state()), () -> request("admin_start", room.id())),
                            new Act("暂停", Look.NORMAL, !"LOBBY".equals(room.state()), () -> request("admin_pause", room.id())),
                            twice("关闭", "admin_close", room.id(), shown)));
        }
        pane.endScroll();
    }

    private int cardHeight() { return pane.px(132, 64); }

    private int height(int cards) { return Math.max(0, cards * (cardHeight() + pane.px(12, 4)) - pane.px(12, 4)); }

    private Rect place(Rect at, int index) { return new Rect(at.x(), at.y() + index * (cardHeight() + pane.px(12, 4)), at.w(), cardHeight()); }

    private void empty(Rect r, String text) { pane.paragraph(text, r.x(), r.y(), pane.text(20), r.w(), HudStyle.MUTED); }

    /** Name and details, the buttons below them. */
    private void card(Rect r, int color, String title, String details, List<Act> acts) {
        pane.canvas().round(r, pane.px(4, 2), 0x0FFFFFFF);
        pane.canvas().fill(r.x(), r.y() + pane.px(4, 2), pane.px(4, 2), r.h() - 2 * pane.px(4, 2), color);
        int x = r.x() + pane.px(22, 9);
        int room = r.right() - pane.px(18, 6) - x;
        int y = r.y() + r.h() * 24 / 100;
        int size = pane.text(24);
        int name = pane.text(title, x, y, size, room * 2 / 3, HudStyle.TEXT) + pane.px(16, 6);
        pane.right(details, x + room, y, pane.text(18), room - name, HudStyle.MUTED);
        pane.naming(title + " ");
        int h = pane.px(50, 24);
        row(new Rect(x, r.bottom() - pane.px(16, 6) - h, room, h), acts);
        pane.naming("");
    }

    /** A button for something that cannot be taken back: the first click only asks. */
    private Act twice(String text, String action, String id, Object shown) {
        boolean asked = confirm.asks(action + id, shown, now());
        return new Act(asked ? "确认" + text : text, Look.DANGER, true, () -> {
            asking = true;
            if (confirm.click(action + id, shown, now())) request(action, id);
        });
    }

    private static long now() { return System.nanoTime() / 1_000_000L; }

    // ── The map somebody edits ──

    private void drawEditor(Rect body) {
        String checklist = CsgoBuyClientState.draftChecklist();
        int bottom = foot(List.of(discard(checklist)), new Act("发布地图", Look.GO, true, () -> request("admin_publish_map", currentMapId())));
        int gap = pane.px(18, 6);
        int side = narrow ? 0 : pane.px(540) + gap;
        Rect inner = panel(new Rect(body.x(), body.y(), body.w() - side, bottom - body.y()), "点位", "点一个点位，再去点方块");
        int size = pane.text(21);
        int high = pane.px(52, 20);
        int text = narrow ? help(null, inner.w() - pane.px(20), checklist) : 0;
        int cell = pane.px(92, 40);
        int cells = pane.px(12, 4);
        int content = high + pane.px(44, 20) + 4 * (cell + cells) + text;
        Rect at = pane.beginScroll("editor", inner, content);

        int label = pane.textWidth("地图 ID", size) + pane.px(24, 8);
        int use = pane.buttonWidth("用这个 ID", size);
        pane.text("地图 ID", at.x(), at.y() + high / 2, size, label, HudStyle.MUTED);
        int box = Math.min(at.w() - label - use - gap, pane.px(560));
        field(mapId, new Rect(at.x() + label, at.y(), box, high));
        pane.button(new Rect(at.x() + label + box + gap, at.y(), use, high), "用这个 ID", size, Look.NORMAL, true, () -> {
            mapId.setValue(currentMapId());
            request("admin_begin_draft", currentMapId());
        });
        int y = at.y() + high;
        pane.text("只能用小写字母、数字、- 和 _", at.x() + label, y + pane.px(20, 9), pane.text(16), at.w() - label, HudStyle.DIM);
        y += pane.px(44, 20);

        int width = (at.w() - cells) / 2;
        for (int i = 0; i < POINTS.length; i++) {
            String[] point = POINTS[i];
            point(new Rect(at.x() + i % 2 * (width + cells), y + i / 2 * (cell + cells), width, cell), point[0], saved(checklist, point[2]),
                    () -> capture(currentMapId(), point[1]));
        }
        if (narrow) help(new Rect(at.x(), y + 4 * (cell + cells), at.w() - pane.px(20), 1), inner.w() - pane.px(20), checklist);
        pane.endScroll();
        if (narrow) return;
        Rect about = panel(new Rect(body.right() - pane.px(540), body.y(), pane.px(540), bottom - body.y()), "说明", "");
        Rect view = pane.beginScroll("help", about, help(null, about.w() - pane.px(20), checklist));
        help(view, about.w() - pane.px(20), checklist);
        pane.endScroll();
    }

    /** How often a point was saved, 0 when it is missing, -1 when the server has not said. */
    static int saved(String checklist, String point) {
        Matcher found = SAVED.matcher(checklist);
        while (found.find()) {
            if (!found.group(1).equals(point)) continue;
            return found.group(2) != null ? Integer.parseInt(found.group(2)) : "✓✔".contains(found.group(3)) ? 1 : 0;
        }
        return -1;
    }

    private void point(Rect r, String name, int saved, Runnable action) {
        boolean hot = pane.hovered(r);
        pane.canvas().round(r, pane.px(4, 2), hot ? 0x30FFFFFF : 0x14FFFFFF);
        pane.zone(name, r, action, null);
        int pad = pane.px(24, 8);
        int middle = r.y() + r.h() / 2;
        String state = saved < 0 ? "" : saved == 0 ? "还没有" : name.contains("出生点") ? saved + " 个" : "已保存";
        int small = pane.text(20);
        int room = r.w() - 2 * pad;
        int icon = saved > 0 ? pane.px(22, 12) : 0;
        int x = r.right() - pad;
        pane.right(state, x, middle, small, room / 2, saved > 0 ? HudStyle.READY : HudStyle.DIM);
        x -= pane.textWidth(state, small) + pane.px(8, 3) + icon;
        if (icon > 0) pane.canvas().icon(Icons.CHECK, x, middle - icon / 2, icon, 0, HudStyle.READY);
        pane.text(name, r.x() + pad, middle, pane.text(24), x - r.x() - pad, HudStyle.TEXT);
    }

    /** What to do and what was done. @param at null only to measure. @return the height */
    private int help(Rect at, int room, String checklist) {
        int size = pane.text(20);
        int gap = pane.px(14, 6);
        int y = at == null ? 0 : at.y();
        int from = y;
        List<String> lines = new ArrayList<>();
        if (!CsgoBuyClientState.adminDraftLastPoint().isBlank()) {
            lines.add("上次保存：" + CsgoBuyClientState.adminDraftLastPoint() + " " + CsgoBuyClientState.adminDraftLastCoordinate());
        }
        if (checklist.isBlank()) lines.add("还没有保存过点位。");
        int first = lines.size();
        lines.addAll(List.of(HELP));
        for (int i = 0; i < lines.size(); i++) {
            if (at != null) pane.paragraph(lines.get(i), at.x(), y, size, room, i < first ? HudStyle.TEXT : HudStyle.MUTED);
            y += pane.paragraphHeight(lines.get(i), size, room) + gap;
        }
        return y - from;
    }

    /** Asks first only when there are points to lose. */
    private Act discard(String checklist) {
        // Not the id in the field: an empty one becomes another suggestion every time.
        String draft = "draft";
        boolean points = CsgoConfirm.hasPoints(checklist);
        confirm.keep(draft);
        boolean asked = points && confirm.asks("discard", draft, now());
        return new Act(asked ? "确认放弃草稿" : "放弃草稿，返回列表", asked ? Look.DANGER : Look.DARK, true, () -> {
            asking = true;
            if (points && !confirm.click("discard", draft, now())) return;
            request("admin_discard_draft", currentMapId());
            closeEditor();
        });
    }

    private void closeEditor() {
        editing = false;
        CsgoBuyClientState.setAdminEditorOpen(false);
    }

    /** The screen closes while somebody points at a block; it comes back to the same map. */
    private void restoreEditor() {
        if (!CsgoBuyClientState.message().startsWith("地图已发布")) {
            publishedConsumed = false;
        } else if (!publishedConsumed) {
            publishedConsumed = true;
            closeEditor();
            return;
        }
        if (editing || !CsgoBuyClientState.adminEditorOpen() || CsgoBuyClientState.adminDraftArenaId().isBlank()) return;
        mapId.setValue(CsgoBuyClientState.adminDraftArenaId());
        editing = true;
    }

    private void capture(String arenaId, String target) {
        String id = sanitizeMapId(arenaId);
        CsgoBuyClientState.setAdminDraftArenaId(id);
        request("admin_capture", id + "|" + target);
        onClose();
    }

    private String currentMapId() { return sanitizeMapId(mapId.getValue()); }

    private static String sanitizeMapId(String raw) {
        String id = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replaceAll("[^a-z0-9_-]", "");
        return id.isBlank() ? suggestedArenaId() : id;
    }

    private static String suggestedArenaId() { return "map" + Math.abs(System.nanoTime() % 10000); }
}
