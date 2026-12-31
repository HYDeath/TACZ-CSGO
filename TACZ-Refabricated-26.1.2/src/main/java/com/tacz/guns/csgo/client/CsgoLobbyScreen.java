package com.tacz.guns.csgo.client;

import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.csgo.client.CsgoBuyClientState.RoomEntry;
import com.tacz.guns.csgo.client.CsgoRoomState.Member;
import com.tacz.guns.csgo.client.CsgoRoomState.Rule;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Pane.Look;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.TextBox;

import java.util.ArrayList;
import java.util.List;

/** The list of rooms, the room this player is in, and the form that creates or changes one. */
public final class CsgoLobbyScreen extends CsgoPanelScreen {
    private static final String[] MODES = {"DEFUSAL", "TEAM_DEATHMATCH"};
    private static final int[] SIZES = {2, 4, 10, 16, 20};
    private static final int[] DEFUSAL_TARGETS = {2, 5, 8, 13, 16, 20, 25, 30};
    private static final int[] TDM_TARGETS = {50, 100, 150, 200};
    private static final long[] STAKES = {0L, 100L, 500L, 1000L};
    private static final String[] SIDES = {"潜伏者", "保卫者", "观战"};
    private static final int BANNER = 0xD116191D;

    private boolean requested;
    /** The next click on a team mate asks the team to put them out. */
    private boolean kicking;
    private boolean form;
    /** The form changes the room this player owns instead of creating one. */
    private boolean editing;
    /** The form has been sent and the server has not answered yet. */
    private boolean pending;
    private long pendingSince;
    private int mode;
    private int size = 2;
    private int target = 13;
    private int stake;
    /** Null until somebody clicks it: then the room takes what its map says, or CS2's friendly fire. */
    private Boolean friendlyFire;
    private boolean midJoin = true;
    private boolean spectate = true;
    private int map;
    private TextBox name;

    public CsgoLobbyScreen() { super("作战大厅"); }

    @Override
    protected void init() {
        if (name == null) name = new TextBox("房间名", 32);
        if (!requested) {
            requested = true;
            request("lobby");
        }
    }

    @Override
    List<String> path() {
        RoomEntry room = currentRoom();
        String second = form ? editing ? "修改房间" : "创建房间" : room == null ? "玩家房间" : room.name();
        return List.of("作战大厅", second);
    }

    /** A form that waits for its answer must not get the answer to something else. */
    @Override
    String refreshes() { return form ? null : "lobby"; }

    @Override
    public void tick() {
        super.tick();
        if (!pending || System.currentTimeMillis() - pendingSince < 6_000L) return;
        pending = false;
        CsgoToastOverlay.pushFromSnapshot("rgb:E56B6B:FB7299:服务器没有回应，请再试一次");
    }

    @Override
    void drawHeader() {
        if (CsgoBuyClientState.isAdmin()) header("管理", true, () -> TaczClientAccess.setScreen(minecraft, new CsgoAdminScreen()));
        header("刷新", true, () -> request("lobby"));
        header("准星", true, () -> TaczClientAccess.setScreen(minecraft, new CsgoCrosshairScreen(this)));
    }

    @Override
    void draw(Rect body) {
        RoomEntry room = currentRoom();
        if (form) drawForm(body);
        else if (room != null) drawRoom(body, room);
        else drawRooms(body);
    }

    // ── All rooms ──

    private static List<RoomEntry> playerRooms() {
        return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate()).toList();
    }

    private static RoomEntry currentRoom() {
        List<RoomEntry> rooms = playerRooms();
        for (RoomEntry room : rooms) if (room.member()) return room;
        return CsgoBuyClientState.inMatch() && !rooms.isEmpty() ? rooms.get(0) : null;
    }

    private void drawRooms(Rect body) {
        List<RoomEntry> rooms = playerRooms();
        int bottom = foot(List.of(), new Act("创建房间", Look.GO, true, this::beginCreate));
        Rect inner = panel(new Rect(body.x(), body.y(), body.w(), bottom - body.y()), "玩家房间", rooms.isEmpty() ? "" : rooms.size() + " 个房间");
        if (rooms.isEmpty()) {
            Rect middle = new Rect(inner.x(), inner.y() + inner.h() / 2 - pane.px(60), inner.w(), pane.px(60));
            pane.centered("还没有房间", middle, pane.text(32), HudStyle.TEXT);
            pane.centered("点「创建房间」开一个。服务器重启后房间会消失，地图会保留。", new Rect(middle.x(), middle.bottom(), middle.w(), pane.px(40)),
                    pane.text(20), HudStyle.MUTED);
            return;
        }
        int card = pane.px(96);
        int step = card + pane.px(10, 4);
        Rect at = pane.beginScroll("rooms", inner, rooms.size() * step - (step - card));
        for (int i = 0; i < rooms.size(); i++) roomCard(rooms.get(i), new Rect(at.x(), at.y() + i * step, at.w(), card));
        pane.naming("");
        pane.endScroll();
    }

    private void roomCard(RoomEntry room, Rect r) {
        Canvas c = pane.canvas();
        c.round(r, pane.px(4, 2), pane.hovered(r) ? 0x1CFFFFFF : 0x0FFFFFFF);
        c.fill(r.x(), r.y() + pane.px(4, 2), pane.px(4, 2), r.h() - 2 * pane.px(4, 2), room.joinable() ? HudStyle.READY : FAINT);
        pane.naming(room.name() + " ");
        int size = pane.text(22);
        int h = pane.px(54);
        int y = r.y() + (r.h() - h) / 2;
        int right = r.right() - pane.px(20, 6);
        int w = Math.max(pane.px(130), pane.buttonWidth("进入", size));
        pane.button(new Rect(right - w, y, w, h), "进入", size, Look.GO, room.joinable(), () -> request("join_room", room.id()));
        right -= w + pane.px(12, 4);
        if (room.allowSpectate()) pane.button(new Rect(right - w, y, w, h), "观战", size, Look.NORMAL, true, () -> request("spectate", room.id()));
        // The numbers stand below each other, also beside a room that nobody may watch.
        right -= w + pane.px(24, 8);
        String count = room.players() + " / " + room.maxPlayers();
        int numbers = pane.px(120, 46);
        pane.right(count, right, r.y() + r.h() / 2, pane.text(28), numbers, HudStyle.TEXT);
        right -= numbers;
        int x = r.x() + pane.px(24, 10);
        pane.text(room.name(), x, r.y() + r.h() * 34 / 100, pane.text(25), right - x, HudStyle.TEXT);
        pane.text(room.map() + " · " + mode(room.mode()) + " · " + state(room.state()) + (room.stakeAmount() > 0 ? " · 押注 " + room.stakeAmount() : "")
                + (room.allowMidJoin() ? " · 可中途加入" : ""), x, r.y() + r.h() * 71 / 100, pane.text(19), right - x, HudStyle.MUTED);
    }

    // ── One room ──

    private void drawRoom(Rect body, RoomEntry room) {
        boolean waiting = "LOBBY".equals(room.state());
        CsgoRoomState.Room details = CsgoRoomState.room() != null && !CsgoRoomState.room().isMap() ? CsgoRoomState.room() : null;
        Member me = details == null || minecraft.player == null ? null : details.members().stream()
                .filter(member -> member.id().equals(minecraft.player.getUUID())).findFirst().orElse(null);

        List<Act> others = new ArrayList<>();
        boolean ready = me != null && me.ready();
        others.add(new Act("退出房间", Look.DANGER, true, () -> request("leave")));
        if (room.owner()) others.add(new Act("修改房间", Look.DARK, waiting, () -> beginEdit(room)));
        if (narrow) others.add(new Act(rulesButton(room), Look.DARK, true, this::openRules));
        if (room.stakeAmount() > 0 && me != null && me.side() < 2) {
            others.add(me.staked() ? new Act("撤销押注", Look.DARK, waiting, () -> request("stake_cancel"))
                    : new Act("确认押注", ready ? Look.GO : Look.DARK, waiting, () -> request("stake_confirm")));
        }
        Act prepare = new Act(ready ? "取消准备" : "准备", ready || room.owner() ? Look.DARK : Look.GO, waiting, () -> request(ready ? "unready" : "ready"));
        if (room.owner()) others.add(prepare);
        String missing = details == null || !waiting ? "" : missing(room, details, me);
        Act main = CsgoMatchHudState.matchActive() ? running(others)
                : room.owner() ? new Act(missing.isEmpty() ? "开始比赛" : missing, Look.GO, waiting && missing.isEmpty(), () -> request("start")) : prepare;
        int bottom = foot(others, main);

        Rect top = new Rect(body.x(), body.y(), body.w(), pane.px(118));
        banner(top, room, me, details == null ? room.players() : (int) details.members().stream().filter(member -> member.side() < 2).count());
        int gap = pane.px(18, 6);
        int y = top.bottom() + pane.px(low ? 14 : 24);
        int third = narrow ? 0 : pane.px(540) + gap;
        int width = (body.w() - third - gap) / 2;
        // The counter-terrorists are at the left, as at the top of the HUD.
        for (int column = 0; column < 2; column++) {
            drawTeam(new Rect(body.x() + column * (width + gap), y, width, bottom - y), 1 - column, room, details, me);
        }
        if (!narrow) drawRules(new Rect(body.right() - pane.px(540), y, pane.px(540), bottom - y), room, details);
    }

    /** What can be called for while the match runs. @return the one large button, or null when there is none */
    private Act running(List<Act> others) {
        // What only the lobby allows has no place here.
        others.removeIf(act -> !act.enabled());
        CsgoCalls.State calls = CsgoCalls.state();
        CsgoCalls.Vote vote = calls.vote();
        if (vote != null) {
            boolean open = vote.own() == 0;
            others.add(new Act("反对", Look.DANGER, open, () -> request("vote", "no")));
            return new Act(open ? "同意：" + vote.caller() + CsgoVoteKeys.what(vote) : "投票 " + vote.yes() + " / " + vote.needed(), Look.GO, open, () -> request("vote", "yes"));
        }
        var self = minecraft.player;
        int side = self == null ? 2 : CsgoMatchHudState.sideOf(self.getUUID());
        if (calls.mayCall() && side < 2) others.add(new Act("暂停（剩 " + calls.timeouts()[side] + " 次）", Look.DARK, true, () -> request("timeout")));
        kicking &= calls.mayKick();
        if (calls.mayKick() && side < 2) others.add(new Act(kicking ? "不踢了" : "投票踢人", kicking ? Look.DARK : Look.DANGER, true, () -> kicking = !kicking));
        if (calls.maySurrender()) others.add(new Act("发起投降", Look.DANGER, true, () -> request("surrender")));
        return calls.mayBegin() ? new Act("提前结束热身", Look.GO, calls.secondsLeft() > 4, () -> request("warmup_end")) : null;
    }

    /** Why the server would not start the match, as far as the room shows it; the owner is ready by starting it. */
    private static String missing(RoomEntry room, CsgoRoomState.Room details, Member me) {
        List<Member> players = details.members().stream().filter(member -> member.online() && member.side() < 2).toList();
        if (players.isEmpty()) return "先加入一队";
        List<Member> unready = players.stream().filter(member -> !member.ready() && member != me).toList();
        if (!unready.isEmpty()) return waitingFor(unready, "准备");
        if (room.stakeAmount() <= 0) return "";
        List<Member> open = players.stream().filter(member -> !member.staked()).toList();
        return open.isEmpty() ? "" : open.contains(me) ? "你还没确认押注" : waitingFor(open, "确认押注");
    }

    private static String waitingFor(List<Member> players, String what) {
        return "等待 " + (players.size() == 1 ? players.getFirst().name() : players.size() + " 人") + " " + what;
    }

    private void banner(Rect r, RoomEntry room, Member me, int players) {
        Canvas c = pane.canvas();
        c.round(r, pane.px(6, 2), BANNER);
        int color = HudStyle.SIDE[me == null || me.side() > 1 ? 0 : me.side()];
        c.shine(r, pane.px(6, 2), r.w() * 45 / 100, HudStyle.fade(color, 61));
        int pad = pane.px(32, 12);
        int right = r.right() - pad;
        int state = Math.max(pane.textWidth(state(room.state()), pane.text(20)), pane.textWidth(players + " / " + room.maxPlayers() + " 人", pane.text(32)));
        pane.right(state(room.state()), right, r.y() + r.h() * 30 / 100, pane.text(20), r.w() / 3, HudStyle.MUTED);
        pane.right(players + " / " + room.maxPlayers() + " 人", right, r.y() + r.h() * 64 / 100, pane.text(32), r.w() / 3, HudStyle.WHITE);
        int x = r.x() + pad;
        int space = right - state - pad - x;
        pane.text(room.map(), x, r.y() + r.h() * 38 / 100, pane.text(42), space, HudStyle.TEXT);
        int team = room.maxPlayers() / 2;
        String details = String.join("  ·  ", mode(room.mode()), team + " 对 " + team,
                "先到 " + room.winTarget() + ("TEAM_DEATHMATCH".equals(room.mode()) ? " 杀" : " 回合"),
                room.stakeAmount() > 0 ? "押注 " + room.stakeAmount() + "，都确认后才能开赛" : room.officialReward() ? "赢家得到官方奖励" : "没有奖励");
        pane.text(details, x, r.y() + r.h() * 73 / 100, pane.text(21), space, HudStyle.MUTED);
    }

    private void drawTeam(Rect r, int side, RoomEntry room, CsgoRoomState.Room details, Member me) {
        Canvas c = pane.canvas();
        int color = HudStyle.SIDE[side];
        int thick = pane.px(4, 2);
        c.round(new Rect(r.x(), r.y(), r.w(), thick), thick, Canvas.TOP, color);
        c.round(new Rect(r.x(), r.y() + thick, r.w(), r.h() - thick), pane.px(6, 2), Canvas.BOTTOM, HudStyle.PANEL);
        int slots = Math.max(1, room.maxPlayers() / 2);
        List<Member> team = details == null ? List.of() : details.members().stream().filter(member -> member.side() == side).toList();
        // Somebody who lost the connection keeps the seat, so they count, too.
        int count = details != null ? team.size() : side == 0 ? room.tPlayers() : room.ctPlayers();
        int pad = pane.px(24, 8);
        int title = r.y() + thick + pane.px(34);
        String numbers = count + " / " + slots;
        pane.right(numbers, r.right() - pad, title, pane.text(28), r.w() / 3, color);
        pane.text(SIDES[side], r.x() + pad, title, pane.text(28), r.w() * 2 / 3 - 2 * pad, color);

        boolean joins = (me == null || me.side() != side) && count < slots;
        Rect view = new Rect(r.x() + pane.px(16, 5), r.y() + thick + pane.px(68), r.w() - 2 * pane.px(16, 5), r.h() - thick - pane.px(68) - pane.px(12, 5));
        int rows = Math.max(slots, team.size());
        // Many players get lower lines before the list has to scroll.
        int step = Math.max(pane.px(50, 24), Math.min((view.h() + pane.px(10, 3)) / rows, pane.px(98)));
        int high = step - Math.max(2, step / 10);
        Rect at = pane.beginScroll("team" + side, view, rows * step - (step - high));
        for (int i = 0; i < rows; i++) {
            Rect row = new Rect(at.x(), at.y() + i * step, at.w(), high);
            if (i < team.size()) {
                member(row, team.get(i), side, me, "LOBBY".equals(room.state()));
                continue;
            }
            boolean join = joins && i == team.size();
            boolean hot = join && pane.hovered(row);
            c.dashed(row, pane.px(2, 1), pane.px(8, 4), hot ? 0x80FFFFFF : 0x29FFFFFF);
            int size = Math.min(pane.text(21), Math.max(12, high * 2 / 5));
            if (!join) {
                pane.centered("空位", row, size, HudStyle.DIM);
                continue;
            }
            int w = pane.textWidth("加入这一队", size);
            int icon = size;
            int x = row.x() + (row.w() - w - icon - pane.px(8, 3)) / 2;
            int ink = hot ? HudStyle.TEXT : HudStyle.DIM;
            c.icon(Icons.PLUS, x, row.y() + (high - icon) / 2, icon, 0, ink);
            pane.text("加入这一队", x + icon + pane.px(8, 3), row.y() + high / 2, size, w, ink);
            pane.zone(SIDES[side] + " 加入", row, () -> request(side == 0 ? "team_t" : "team_ct"), null);
        }
        pane.endScroll();
    }

    private void member(Rect r, Member member, int side, Member me, boolean waiting) {
        Canvas c = pane.canvas();
        int color = HudStyle.SIDE[side];
        c.round(r, pane.px(4, 2), HudStyle.fade(color, me != null && member.id().equals(me.id()) ? 51 : 23));
        int face = r.h() * 66 / 100;
        int x = r.x() + (r.h() - face) / 2 + pane.px(3);
        int top = r.y() + (r.h() - face) / 2;
        c.face(CsgoMatchHudOverlay.skinOf(member.id(), member.name()), x, top, face, member.online() ? HudStyle.WHITE : 0xFF606060);
        c.fill(x, top + face - pane.px(3, 1), face, pane.px(3, 1), color);
        x += face + pane.px(18, 6);
        int middle = r.y() + r.h() / 2;
        int right = r.right() - pane.px(18, 6);
        int size = Math.min(pane.text(25), Math.max(12, r.h() * 2 / 5));
        if (waiting || !member.online()) {
            String state = !member.online() ? "断线" : member.ready() ? "已准备" : "未准备";
            int small = Math.min(pane.text(20), size);
            pane.right(state, right, middle, small, right - x, member.online() && member.ready() ? HudStyle.READY : HudStyle.DIM);
            right -= pane.textWidth(state, small) + pane.px(12, 4);
        }
        if (kicking && me != null && side == CsgoMatchHudState.sideOf(me.id()) && member.online() && !member.id().equals(me.id())) {
            int w = pane.buttonWidth("请出", size);
            int h = Math.min(r.h() - 2 * pane.px(6, 2), pane.px(44));
            pane.button(new Rect(right - w, middle - h / 2, w, h), "请出", size, Look.DANGER, true, () -> {
                kicking = false;
                request("votekick", member.id().toString());
            });
            right -= w + pane.px(12, 4);
        }
        int star = member.owner() ? size : 0;
        x += pane.text(member.name(), x, middle, size, right - x - star - pane.px(8, 3), member.online() ? HudStyle.TEXT : HudStyle.DIM);
        if (star > 0) c.icon(Icons.STAR, x + pane.px(8, 3), middle - star / 2, star, 0, HudStyle.T);
    }

    private static String rulesButton(RoomEntry room) { return room.owner() && "LOBBY".equals(room.state()) ? "修改规则" : "查看规则"; }

    /** Only what is different from CS2; the page of the rules has everything. */
    private void drawRules(Rect r, RoomEntry room, CsgoRoomState.Room details) {
        List<Rule> changed = details == null ? List.of() : details.rules().stream().filter(Rule::changed).toList();
        Rect inner = panel(r, "房间规则", changed.isEmpty() ? "" : "和 CS2 不同：" + changed.size() + " 条");
        int button = pane.px(56);
        pane.button(new Rect(inner.x(), inner.bottom() - button, inner.w(), button), rulesButton(room), pane.text(22), Look.NORMAL, true, this::openRules);
        Rect view = new Rect(inner.x(), inner.y() - pane.px(6), inner.w(), inner.h() - button - pane.px(8, 3));
        int high = pane.px(62, 20);
        int size = pane.text(21);
        String rest = details == null ? "" : changed.isEmpty() ? "全部规则都和 CS2 一样" : "其他规则都和 CS2 一样";
        Rect at = pane.beginScroll("changed", view, changed.size() * high + pane.px(50));
        int y = at.y();
        for (Rule rule : changed) {
            line(at.x(), y, at.w());
            String value = rule.text(rule.value());
            int middle = y + high / 2;
            int w = Math.min(at.w() / 2, pane.textWidth(value, size));
            pane.right(value, at.right(), middle, size, w, HudStyle.T);
            int space = at.w() - w - pane.px(16, 6);
            int label = pane.text(rule.label(), at.x(), middle, size, space, HudStyle.TEXT) + pane.px(12, 5);
            standard(rule, at.x() + label, middle, space - label);
            y += high;
        }
        line(at.x(), y, at.w());
        pane.text(rest, at.x(), y + pane.px(28), pane.text(18), at.w(), HudStyle.DIM);
        pane.endScroll();
    }

    /** What CS2 has, where there is room for it. */
    private void standard(Rule rule, int x, int y, int space) {
        String text = "CS2 " + rule.text(rule.standard());
        if (pane.textWidth(text, pane.text(16)) <= space) pane.text(text, x, y, pane.text(16), space, HudStyle.OFF);
    }

    private void openRules() {
        // A server without this action still has the command.
        if (CsgoRoomState.room() != null) request("rules");
        else if (minecraft.player != null) minecraft.player.connection.sendCommand("csgo rules");
    }

    // ── The form ──

    private void beginCreate() {
        editing = false;
        friendlyFire = null;
        if (name.getValue().isBlank()) name.setValue("房间" + Math.abs(System.nanoTime() % 10000));
        form = true;
    }

    private void beginEdit(RoomEntry room) {
        editing = true;
        form = true;
        name.setValue(room.name());
        mode = "TEAM_DEATHMATCH".equals(room.mode()) ? 1 : 0;
        size = 2;
        for (int i = 0; i < SIZES.length; i++) if (SIZES[i] == room.maxPlayers()) size = i;
        target = room.winTarget();
        stake = 0;
        for (int i = 0; i < STAKES.length; i++) if (STAKES[i] == room.stakeAmount()) stake = i;
        friendlyFire = room.friendlyFire();
        midJoin = room.allowMidJoin();
        spectate = room.allowSpectate();
        List<RoomEntry> maps = maps();
        for (int i = maps.size() - 1; i >= 0; i--) {
            if (maps.get(i).id().equalsIgnoreCase(room.map()) || maps.get(i).map().equalsIgnoreCase(room.map())) map = i;
        }
    }

    private void drawForm(Rect body) {
        List<RoomEntry> maps = maps();
        boolean possible = editing || !maps.isEmpty();
        boolean stakes = STAKES[stake] > 0;
        int bottom = foot(List.of(new Act("返回", Look.DARK, true, () -> {
            form = false;
            pending = false;
        })), new Act(pending ? "等待服务器…" : editing ? "确认修改" : "确认创建", Look.GO, possible && !pending, this::submit));
        int gap = pane.px(18, 6);
        int side = narrow ? 0 : pane.px(540) + gap;
        Rect inner = panel(new Rect(body.x(), body.y(), body.w() - side, bottom - body.y()), editing ? "修改房间" : "新房间", "");
        String note = maps.isEmpty() ? "还没有发布过的地图，请先让管理员创建地图。" : stakes ? "押注房间不能中途加入，所有人确认押注后才能开赛。"
                : "回合时间、起始金钱这些规则按地图和 CS2 的默认值，建好以后可以在房间里逐条改。";
        int ink = maps.isEmpty() ? HudStyle.WARN : HudStyle.MUTED;
        int small = pane.text(20);
        if (!narrow) {
            Rect about = panel(new Rect(body.right() - pane.px(540), body.y(), pane.px(540), bottom - body.y()), "说明", "");
            int y = about.y();
            for (String text : List.of(note, "所有选手都准备好以后，房主才能开始比赛。", "房间在服务器重启后会消失，地图会保留。")) {
                line(about.x(), y, about.w());
                y += pane.px(16, 6);
                y += pane.paragraph(text, about.x(), y, small, about.w(), text.equals(note) ? ink : HudStyle.DIM) + pane.px(16, 6);
            }
        }
        int high = pane.px(52, 20);
        int step = Math.max(high + 2, Math.min((inner.h() + pane.px(10, 3)) / 9, pane.px(70)));
        int below = narrow ? pane.paragraphHeight(note, small, inner.w() - pane.px(20)) + gap : 0;
        Rect at = pane.beginScroll("form", inner, 9 * step + below);
        int label = Math.max(pane.px(190), pane.textWidth("中途加入", pane.text(21)) + pane.px(20, 8));
        int across = Math.min(at.w(), pane.px(900));
        Rect row = new Rect(at.x(), at.y(), across, high);
        pane.text("房间名", row.x(), row.y() + high / 2, pane.text(21), label, HudStyle.MUTED);
        field(name, new Rect(row.x() + label, row.y(), row.w() - label, high));
        choice(row = down(row, step), label, "地图", maps.isEmpty() ? "没有地图" : maps.get(mapIndex()).name(), maps.size() > 1, by -> map = Math.floorMod(mapIndex() + by, maps.size()));
        choice(row = down(row, step), label, "模式", mode(MODES[mode]), true, by -> {
            mode = 1 - mode;
            target = mode == 1 ? 100 : 13;
        });
        choice(row = down(row, step), label, "人数", SIZES[size] / 2 + " 对 " + SIZES[size] / 2, true, by -> size = Math.floorMod(size + by, SIZES.length));
        int[] targets = mode == 1 ? TDM_TARGETS : DEFUSAL_TARGETS;
        choice(row = down(row, step), label, "目标", "先到 " + target + (mode == 1 ? " 杀" : " 回合"), true, by -> target = by > 0 ? nextTarget(targets, target) : previousTarget(targets, target));
        choice(row = down(row, step), label, "押注", stakes ? String.valueOf(STAKES[stake]) : "不押注，官方奖励", true, by -> {
            stake = Math.floorMod(stake + by, STAKES.length);
            if (STAKES[stake] > 0) midJoin = false;
        });
        choice(row = down(row, step), label, "友伤", friendlyFire == null ? "默认" : friendlyFire ? "开" : "关", true, by -> friendlyFire = friendlyFire != null && !friendlyFire);
        choice(row = down(row, step), label, "中途加入", midJoin && !stakes ? "允许" : "禁止", !stakes, by -> midJoin = !midJoin);
        choice(row = down(row, step), label, "观战", spectate ? "允许" : "禁止", true, by -> spectate = !spectate);
        if (narrow) pane.paragraph(note, at.x(), row.y() + step, small, inner.w() - pane.px(20), ink);
        pane.endScroll();
    }

    private static Rect down(Rect r, int by) { return new Rect(r.x(), r.y() + by, r.w(), r.h()); }

    private void submit() {
        pending = true;
        pendingSince = System.currentTimeMillis();
        // The answer comes as a message, and the last one can still be there.
        CsgoBuyClientState.message("");
        String text = name.getValue().replace('|', '_').trim();
        RoomEntry room = currentRoom();
        String id = editing && room != null ? room.id() : text.isEmpty() ? "room" + Math.abs(System.nanoTime() % 10000) : text.replace(' ', '_');
        List<RoomEntry> maps = maps();
        request(editing ? "update_room" : "create_room", id + "|" + text + "|" + MODES[mode] + "|" + Math.min(2, SIZES[size]) + "|" + SIZES[size]
                + "|" + target + "|" + STAKES[stake] + "|" + (friendlyFire == null || friendlyFire)
                + "|" + (midJoin && STAKES[stake] == 0) + "|" + spectate + "|" + (maps.isEmpty() ? "world" : maps.get(mapIndex()).id())
                // The form before this one showed friendly fire as off without being asked: "ff" says somebody chose it.
                + (friendlyFire == null ? "" : "|ff"));
    }

    /** The form closes when the server has done what it asked for; otherwise the server's reason is on the screen. */
    @Override
    public void rebuild() {
        if (!pending || CsgoBuyClientState.message().isBlank()) return;
        pending = false;
        if (CsgoBuyClientState.message().contains(editing ? "规则已更新" : "房间已创建")) form = false;
    }

    private static List<RoomEntry> maps() {
        return CsgoBuyClientState.rooms().stream().filter(room -> room.isTemplate() && !"MAP_DRAFT".equals(room.state())).toList();
    }

    private int mapIndex() { return Math.clamp(map, 0, Math.max(0, maps().size() - 1)); }

    /** The next larger value, and from the largest back to the first. A value set in the rules menu need not be in the list. */
    static int nextTarget(int[] values, int current) {
        for (int value : values) if (value > current) return value;
        return values[0];
    }

    static int previousTarget(int[] values, int current) {
        for (int i = values.length - 1; i >= 0; i--) if (values[i] < current) return values[i];
        return values[values.length - 1];
    }

    private static String mode(String mode) { return "TEAM_DEATHMATCH".equals(mode) ? "团队死斗" : "爆破"; }

    static String state(String state) {
        return switch (state) {
            case "CREATED", "LOBBY" -> "等待开始";
            case "STARTING" -> "准备开始";
            case "FINISHED", "CLOSED" -> "已结束";
            default -> "比赛中";
        };
    }
}
