package com.tacz.guns.csgo.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.util.List;

public final class CsgoLobbyScreen extends CsgoPanelScreen {
    private enum Page { ROOMS, CREATE, ROOM }
    private Page page = Page.ROOMS;
    private int modeIndex;
    private int sizeIndex = 2;
    private int targetIndex = 1;
    private int stakeIndex;
    private int friendlyFireIndex;
    private int midJoinIndex;
    private int spectateIndex = 1;
    private int mapIndex;
    private String roomName = "";
    private EditBox roomNameBox;
    private boolean requested;
    private boolean pendingCreate;
    private boolean pendingUpdate;
    private boolean editing;

    private static final String[] MODES = {"DEFUSAL", "TEAM_DEATHMATCH"};
    private static final String[] MODE_LABELS = {"爆破", "团队"};
    private static final int[] SIZES = {2, 4, 10, 16, 20};
    private static final int[] DEFUSAL_TARGETS = {8, 13, 16};
    private static final int[] TDM_TARGETS = {50, 100, 150, 200};
    private static final long[] STAKES = {0L, 100L, 500L, 1000L};

    public CsgoLobbyScreen() { super("CSGO tactical desk"); }

    @Override
    protected void addPanelWidgets() {
        if (!requested) { requested = true; request("lobby"); }
        if (CsgoBuyClientState.isAdmin()) headerButton(88, "管理", () -> com.tacz.guns.client.compat.TaczClientAccess.setScreen(minecraft, new CsgoAdminScreen()));
        headerButton(74, "刷新", () -> request("lobby"));
        headerButton(80, "创建房间", () -> {
            editing = false;
            page = Page.CREATE;
            ensureRoomName();
            rebuild();
        });
        applyCreateResult();
        if (page == Page.CREATE) addCreateWidgets();
        else if (currentRoom() != null) addRoomWidgets(currentRoom());
        else addRoomListWidgets();
    }

    @Override
    public void tick() {
        if (page != Page.CREATE) super.tick();
    }

    private void addRoomListWidgets() {
        List<CsgoBuyClientState.RoomEntry> rooms = playerRooms();
        for (int i = 0; i < rooms.size() && i < 6; i++) {
            CsgoBuyClientState.RoomEntry room = rooms.get(i);
            int rowY = 88 + i * 48;
            buttonD(702, rowY + 8, 88, 22, "进入房间", () -> { request("join_room", room.id()); page = Page.ROOM; }).active = room.joinable();
            if (room.allowSpectate()) buttonD(798, rowY + 8, 88, 22, "观战", () -> request("spectate", room.id()));
        }
    }

    private void addRoomWidgets(CsgoBuyClientState.RoomEntry room) {
        buttonD(30, 214, 98, 24, "加入潜伏者", () -> request("team_t"));
        buttonD(140, 214, 98, 24, "加入保卫者", () -> request("team_ct"));
        buttonD(250, 214, 78, 24, "准备", () -> request("ready")).active = "LOBBY".equals(room.state());
        buttonD(340, 214, 78, 24, "退出房间", () -> { request("leave"); page = Page.ROOMS; });
        buttonD(430, 214, 78, 24, "开始", () -> request("start")).active = room.owner() && "LOBBY".equals(room.state());
        buttonD(520, 214, 98, 24, "编辑规则", () -> beginEdit(room)).active = room.owner() && "LOBBY".equals(room.state());
        if (room.stakeAmount() > 0) {
            buttonD(30, 248, 110, 24, "确认押注", () -> request("stake_confirm"))
                    .active = "LOBBY".equals(room.state());
            buttonD(150, 248, 110, 24, "撤销押注", () -> request("stake_cancel"))
                    .active = "LOBBY".equals(room.state());
        }
    }

    private void addCreateWidgets() {
        int x = sx(42);
        int y = sy(112);
        ensureRoomName();
        roomNameBox = new EditBox(font, x, y, sw(310), sh(22), Component.literal("房间名"));
        roomNameBox.setValue(roomName);
        roomNameBox.setResponder(value -> roomName = value);
        addRenderableWidget(roomNameBox);
        buttonD(42, 146, 142, 24, "地图: " + selectedMapName(), () -> { cycleMap(); rebuild(); });
        buttonD(42, 180, 142, 24, "模式: " + MODE_LABELS[modeIndex], () -> { modeIndex = (modeIndex + 1) % MODES.length; targetIndex = 0; rebuild(); });
        buttonD(42, 214, 142, 24, "人数: " + SIZES[sizeIndex] / 2 + "v" + SIZES[sizeIndex] / 2, () -> { sizeIndex = (sizeIndex + 1) % SIZES.length; rebuild(); });
        buttonD(210, 146, 142, 24, "目标: " + selectedTarget(), () -> { targetIndex = (targetIndex + 1) % targets().length; rebuild(); });
        buttonD(210, 180, 142, 24, STAKES[stakeIndex] == 0 ? "赌注: 官方奖励" : "赌注: " + STAKES[stakeIndex], () -> {
            stakeIndex = (stakeIndex + 1) % STAKES.length;
            if (STAKES[stakeIndex] > 0) midJoinIndex = 1;
            rebuild();
        });
        buttonD(210, 214, 142, 24, friendlyFireIndex == 0 ? "友伤: 关闭" : "友伤: 开启", () -> { friendlyFireIndex = 1 - friendlyFireIndex; rebuild(); });
        buttonD(42, 248, 142, 24, midJoinIndex == 0 && STAKES[stakeIndex] == 0 ? "中途加入: 允许" : "中途加入: 禁止", () -> {
            if (STAKES[stakeIndex] > 0) return;
            midJoinIndex = 1 - midJoinIndex;
            rebuild();
        }).active = STAKES[stakeIndex] == 0;
        buttonD(210, 248, 142, 24, spectateIndex == 1 ? "观战: 允许" : "观战: 禁止", () -> { spectateIndex = 1 - spectateIndex; rebuild(); });
        buttonD(42, 294, 120, 26, editing ? "确认修改" : "确认创建", () -> {
            if (!editing && mapTemplates().isEmpty()) return;
            if (editing) {
                pendingUpdate = true;
                request("update_room", payload());
            } else {
                pendingCreate = true;
                request("create_room", payload());
            }
        }).active = editing || !mapTemplates().isEmpty();
        buttonD(178, 294, 88, 26, "返回", () -> {
            page = editing ? Page.ROOM : Page.ROOMS;
            editing = false;
            pendingCreate = false;
            pendingUpdate = false;
            rebuild();
        });
    }

    private String payload() {
        String id = editing && currentRoom() != null
                ? currentRoom().id()
                : sanitize(roomName.isBlank() ? "room" + Math.abs(System.nanoTime() % 10000) : roomName);
        return id + "|" + roomName + "|" + MODES[modeIndex] + "|" + Math.min(2, SIZES[sizeIndex]) + "|" + SIZES[sizeIndex]
                + "|" + selectedTarget() + "|" + STAKES[stakeIndex] + "|" + (friendlyFireIndex == 1)
                + "|" + (midJoinIndex == 0) + "|" + (spectateIndex == 1) + "|" + selectedMapId();
    }

    private List<CsgoBuyClientState.RoomEntry> mapTemplates() {
        return CsgoBuyClientState.rooms().stream()
                .filter(room -> room.isTemplate() && !"MAP_DRAFT".equals(room.state()))
                .toList();
    }

    private List<CsgoBuyClientState.RoomEntry> playerRooms() {
        return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate()).toList();
    }

    private void cycleMap() {
        List<CsgoBuyClientState.RoomEntry> maps = mapTemplates();
        if (!maps.isEmpty()) mapIndex = (mapIndex + 1) % maps.size();
    }

    private String selectedMapId() {
        List<CsgoBuyClientState.RoomEntry> maps = mapTemplates();
        return maps.isEmpty() ? "world" : maps.get(Math.min(mapIndex, maps.size() - 1)).id();
    }

    private String selectedMapName() {
        List<CsgoBuyClientState.RoomEntry> maps = mapTemplates();
        return maps.isEmpty() ? "默认世界" : maps.get(Math.min(mapIndex, maps.size() - 1)).name();
    }

    private int[] targets() { return modeIndex == 1 ? TDM_TARGETS : DEFUSAL_TARGETS; }
    private int selectedTarget() { int[] values = targets(); return values[Math.min(targetIndex, values.length - 1)]; }

    private void ensureRoomName() { if (roomName.isBlank()) roomName = "房间" + Math.abs(System.nanoTime() % 10000); }

    private void beginEdit(CsgoBuyClientState.RoomEntry room) {
        editing = true;
        page = Page.CREATE;
        roomName = room.name();
        modeIndex = "TEAM_DEATHMATCH".equals(room.mode()) ? 1 : 0;
        sizeIndex = indexOf(SIZES, room.maxPlayers(), 2);
        targetIndex = indexOf(targets(), room.winTarget(), 0);
        stakeIndex = 0;
        for (int i = 0; i < STAKES.length; i++) {
            if (STAKES[i] == room.stakeAmount()) stakeIndex = i;
        }
        friendlyFireIndex = room.friendlyFire() ? 1 : 0;
        midJoinIndex = room.allowMidJoin() ? 0 : 1;
        spectateIndex = room.allowSpectate() ? 1 : 0;
        List<CsgoBuyClientState.RoomEntry> maps = mapTemplates();
        for (int i = 0; i < maps.size(); i++) {
            if (maps.get(i).id().equalsIgnoreCase(room.map()) || maps.get(i).map().equalsIgnoreCase(room.map())) {
                mapIndex = i;
                break;
            }
        }
        rebuild();
    }

    private static int indexOf(int[] values, int target, int fallback) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == target) return i;
        }
        return fallback;
    }

    private void applyCreateResult() {
        String message = CsgoBuyClientState.message();
        if (pendingUpdate && message.contains("规则已更新")) {
            pendingUpdate = false;
            editing = false;
            page = Page.ROOM;
        } else if (pendingUpdate && (message.contains("只有") || message.contains("不在") || message.contains("无法")
                || message.contains("超过") || message.contains("无效") || message.contains("错误") || message.contains("不完整"))) {
            pendingUpdate = false;
            page = Page.CREATE;
        } else if (pendingCreate && message.contains("房间已创建")) {
            pendingCreate = false;
            editing = false;
            page = Page.ROOM;
        } else if (pendingCreate && (message.contains("已存在") || message.contains("失败") || message.contains("错误")
                || message.contains("不完整") || message.contains("没有") || message.contains("模板")
                || message.contains("无效") || message.contains("规则"))) {
            pendingCreate = false;
            page = Page.CREATE;
        }
    }

    private CsgoBuyClientState.RoomEntry currentRoom() {
        return CsgoBuyClientState.rooms().stream()
                .filter(room -> room.member() && !room.isTemplate() && !"MAP_TEMPLATE".equals(room.state()))
                .findFirst()
                .orElseGet(() -> CsgoBuyClientState.inMatch() && !playerRooms().isEmpty() ? playerRooms().get(0) : null);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        title(g, "CSGO  /  作战大厅");
        if (page == Page.CREATE || ((pendingCreate || pendingUpdate) && (editing || currentRoom() == null))) renderCreate(g);
        else if (currentRoom() != null) renderRoom(g, currentRoom());
        else renderRooms(g);
        renderWidgets(g, mouseX, mouseY, partialTick);
        status(g);
    }

    private void renderRooms(GuiGraphicsExtractor g) {
        section(g, "房间列表", sx(18), sy(58), sx(680) - sx(18));
        section(g, "操作", sx(702), sy(58), innerRight() - sx(702));
        List<CsgoBuyClientState.RoomEntry> rooms = playerRooms();
        if (rooms.isEmpty()) {
            text(g, "暂无玩家房间。点击创建房间并选择地图。", sx(28), sy(120), MUTED);
            text(g, "玩家房间重启后不会保留；已发布的地图模板会保留，可再开房间。", sx(28), sy(142), DIM);
        }
        for (int i = 0; i < rooms.size() && i < 6; i++) renderRoomRow(g, rooms.get(i), 88 + i * 48);
    }

    private void renderRoom(GuiGraphicsExtractor g, CsgoBuyClientState.RoomEntry room) {
        section(g, "房间规则", sx(18), sy(58), sx(438) - sx(18));
        section(g, "阵营", sx(462), sy(58), innerRight() - sx(462));
        panel(g, sx(24), sy(84), sx(438), sy(190), PANEL_SOFT);
        panel(g, sx(462), sy(84), sx(890), sy(190), PANEL_SOFT);
        text(g, room.name() + " / " + label(room.mode()) + (room.owner() ? " / 你是房主" : ""), sx(42), sy(98), TEXT);
        text(g, "地图: " + room.map() + "    状态: " + room.state(), sx(42), sy(118), MUTED);
        text(g, "人数: " + room.players() + "/" + room.maxPlayers() + "    目标: " + room.winTarget(), sx(42), sy(138), TEXT);
        text(g, room.stakeAmount() == 0 ? "奖励: 官方默认奖励" : "玩家赌约: " + room.stakeAmount() + "（大厅确认押注后才能开赛）", sx(42), sy(158), AMBER);
        text(g, "友伤: " + yes(room.friendlyFire()) + "    中途加入: " + yes(room.allowMidJoin()) + "    观战: " + yes(room.allowSpectate()), sx(42), sy(176), DIM);
        text(g, "潜伏者: " + room.tPlayers(), sx(486), sy(108), RED);
        text(g, "保卫者: " + room.ctPlayers(), sx(486), sy(132), BLUE);
        text(g, "先进房间再选阵营。房主点开始会自动准备。", sx(486), sy(158), MUTED);
    }

    private void renderCreate(GuiGraphicsExtractor g) {
        section(g, editing ? "编辑规则" : "创建房间", sx(18), sy(58), sx(390) - sx(18));
        section(g, "预览", sx(410), sy(58), innerRight() - sx(410));
        panel(g, sx(24), sy(86), sx(390), sy(350), PANEL_SOFT);
        panel(g, sx(410), sy(86), sx(890), sy(262), PANEL_SOFT);
        text(g, "地图: " + selectedMapName(), sx(430), sy(112), MUTED);
        text(g, "模式: " + MODE_LABELS[modeIndex], sx(430), sy(138), TEXT);
        text(g, "人数: " + SIZES[sizeIndex] / 2 + "v" + SIZES[sizeIndex] / 2, sx(430), sy(164), TEXT);
        text(g, (modeIndex == 1 ? "击杀目标: " : "胜利回合: ") + selectedTarget(), sx(430), sy(190), TEXT);
        text(g, STAKES[stakeIndex] == 0 ? "奖励: 官方默认奖励" : "玩家赌约: " + STAKES[stakeIndex], sx(430), sy(216), AMBER);
        text(g, "赌注详细物品/尘枢珠确认在房间内准备阶段处理。", sx(430), sy(242), MUTED);
        text(g, modeIndex == 1 ? "计时 冻结10s / 对局10分钟" : "计时 冻结15s / 回合115s / C4 40s", sx(430), sy(268), DIM);
        if (pendingCreate) text(g, "正在创建房间，等待服务器确认…", sx(42), sy(360), AMBER);
        if (pendingUpdate) text(g, "正在保存规则，等待服务器确认…", sx(42), sy(360), AMBER);
        if (mapTemplates().isEmpty()) text(g, "还没有已发布的地图模板，请让管理员先创建地图。", sx(42), sy(384), RED);
    }

    private void renderRoomRow(GuiGraphicsExtractor g, CsgoBuyClientState.RoomEntry room, int designY) {
        panel(g, sx(18), sy(designY), sx(680), sy(designY + 38), PANEL_SOFT);
        g.fill(sx(18), sy(designY + 5), sx(22), sy(designY + 33), room.joinable() ? GREEN : RED);
        text(g, room.name() + (room.owner() ? "  房主" : room.member() ? "  房内" : ""), sx(32), sy(designY + 8), TEXT);
        text(g, room.map() + " / " + label(room.mode()) + " / " + ruleLabel(room), sx(32), sy(designY + 22), MUTED);
        text(g, room.players() + "/" + room.maxPlayers(), sx(590), sy(designY + 8), AMBER);
        text(g, "T " + room.tPlayers() + "   CT " + room.ctPlayers(), sx(590), sy(designY + 22), MUTED);
    }

    private static String ruleLabel(CsgoBuyClientState.RoomEntry room) {
        if (!room.joinable() && !room.allowSpectate()) return "不可加入 / 不可观战";
        if (room.allowSpectate() && room.allowMidJoin()) return "可观战 / 可中途加入";
        if (room.allowSpectate()) return "可观战";
        return "可中途加入";
    }

    private static String sanitize(String value) { return value.replace('|', '_').replace(' ', '_'); }
    private static String label(String mode) { return "TEAM_DEATHMATCH".equals(mode) ? "团队" : "爆破"; }
    private static String yes(boolean value) { return value ? "允许" : "禁止"; }
}
