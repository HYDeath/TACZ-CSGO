package com.tacz.guns.csgo.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

public final class CsgoAdminScreen extends CsgoPanelScreen {
    private boolean requested;
    private int createStep;
    private boolean publishedConsumed;
    private String draftArenaId;
    private EditBox mapIdBox;

    public CsgoAdminScreen() { super("CSGO admin console"); }

    @Override
    protected void addPanelWidgets() {
        if (!requested) { requested = true; request("admin"); }
        restoreCreateStep();
        headerButton(86, "刷新", () -> request("admin"));
        headerButton(86, "创建地图", () -> {
            if (draftArenaId == null || draftArenaId.isBlank()) {
                draftArenaId = CsgoBuyClientState.adminDraftArenaId().isBlank()
                        ? suggestedArenaId() : CsgoBuyClientState.adminDraftArenaId();
            }
            CsgoBuyClientState.setAdminDraftArenaId(draftArenaId);
            createStep = 1;
            CsgoBuyClientState.setAdminEditorOpen(true);
            request("admin_begin_draft", draftArenaId);
            rebuild();
        });
        if (createStep > 0) {
            addCreateWidgets();
            return;
        }
        List<CsgoBuyClientState.RoomEntry> templates = templates();
        List<CsgoBuyClientState.RoomEntry> liveRooms = liveRooms();
        int y = top + 84;
        int row = 0;
        for (int i = 0; i < templates.size() && row < 4; i++, row++) {
            CsgoBuyClientState.RoomEntry room = templates.get(i);
            int rowY = y + row * 42;
            button(left + panelWidth - 324, rowY + 8, 56, 20, "A点", () -> capture(room.id(), "A"));
            button(left + panelWidth - 262, rowY + 8, 56, 20, "B点", () -> capture(room.id(), "B"));
            button(left + panelWidth - 200, rowY + 8, 56, 20, "编辑", () -> {
                draftArenaId = room.id();
                CsgoBuyClientState.setAdminDraftArenaId(room.id());
                createStep = 1;
                CsgoBuyClientState.setAdminEditorOpen(true);
                request("admin_begin_draft", room.id());
                rebuild();
            });
            button(left + panelWidth - 138, rowY + 8, 56, 20, "删除", () -> request("admin_delete_map", room.id()));
        }
        for (int i = 0; i < liveRooms.size() && row < 7; i++, row++) {
            CsgoBuyClientState.RoomEntry room = liveRooms.get(i);
            int rowY = y + row * 42;
            button(left + panelWidth - 244, rowY + 8, 56, 20, "开始", () -> request("admin_start", room.id()));
            button(left + panelWidth - 182, rowY + 8, 56, 20, "暂停", () -> request("admin_pause", room.id()));
            button(left + panelWidth - 120, rowY + 8, 56, 20, "关闭", () -> request("admin_close", room.id()));
        }
    }

    private void addCreateWidgets() {
        String id = sanitizeMapId(draftArenaId == null ? suggestedArenaId() : draftArenaId);
        draftArenaId = id;
        CsgoBuyClientState.setAdminDraftArenaId(id);
        int x = left + 42;
        int y = top + 96;
        mapIdBox = new EditBox(font, x, y, 186, 22, Component.literal("地图ID"));
        mapIdBox.setValue(id);
        mapIdBox.setMaxLength(64);
        mapIdBox.setResponder(value -> {
            draftArenaId = sanitizeMapId(value);
            CsgoBuyClientState.setAdminDraftArenaId(draftArenaId);
        });
        addRenderableWidget(mapIdBox);
        button(x + 194, y, 88, 22, "确认草稿", () -> request("admin_begin_draft", currentMapId()));
        button(x, y + 32, 120, 22, "保存T出生", () -> capture(currentMapId(), "T_SPAWN"));
        button(x, y + 64, 120, 22, "保存CT出生", () -> capture(currentMapId(), "CT_SPAWN"));
        button(x, y + 96, 120, 22, "保存观察点", () -> capture(currentMapId(), "SPECTATOR"));
        button(x + 150, y + 32, 120, 22, "设置A包点", () -> capture(currentMapId(), "A"));
        button(x + 150, y + 64, 120, 22, "设置B包点", () -> capture(currentMapId(), "B"));
        button(x + 150, y + 96, 120, 22, "C4重置点", () -> capture(currentMapId(), "BOMB_RESET"));
        button(x + 150, y + 128, 120, 22, "边界点1", () -> capture(currentMapId(), "BOUNDS_1"));
        button(x + 150, y + 160, 120, 22, "边界点2", () -> capture(currentMapId(), "BOUNDS_2"));
        button(x + 150, y + 194, 120, 24, "发布地图", () -> request("admin_publish_map", currentMapId()));
        button(x, y + 194, 120, 24, "返回列表", () -> {
            request("admin_discard_draft", currentMapId());
            createStep = 0;
            draftArenaId = null;
            CsgoBuyClientState.setAdminEditorOpen(false);
            rebuild();
        });
    }

    private void restoreCreateStep() {
        String message = CsgoBuyClientState.message();
        if (!message.startsWith("地图已发布")) {
            publishedConsumed = false;
        } else if (!publishedConsumed) {
            publishedConsumed = true;
            createStep = 0;
            draftArenaId = null;
            CsgoBuyClientState.setAdminEditorOpen(false);
            return;
        }
        if (createStep > 0) return;
        if (CsgoBuyClientState.adminEditorOpen()
                && (!CsgoBuyClientState.adminDraftArenaId().isBlank() || !CsgoBuyClientState.draftChecklist().isBlank())) {
            createStep = 1;
            if (draftArenaId == null || draftArenaId.isBlank()) {
                draftArenaId = CsgoBuyClientState.adminDraftArenaId();
            }
        }
    }

    private void capture(String arenaId, String target) {
        String id = sanitizeMapId(arenaId);
        CsgoBuyClientState.setAdminDraftArenaId(id);
        request("admin_capture", id + "|" + target);
        onClose();
    }

    private String currentMapId() {
        return sanitizeMapId(draftArenaId == null ? CsgoBuyClientState.adminDraftArenaId() : draftArenaId);
    }

    private static String sanitizeMapId(String raw) {
        String id = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        id = id.replaceAll("[^a-z0-9_-]", "");
        return id.isBlank() ? suggestedArenaId() : id;
    }

    private static String suggestedArenaId() { return "map" + Math.abs(System.nanoTime() % 10000); }

    private static List<CsgoBuyClientState.RoomEntry> templates() {
        return CsgoBuyClientState.rooms().stream().filter(CsgoBuyClientState.RoomEntry::isTemplate).toList();
    }

    private static List<CsgoBuyClientState.RoomEntry> liveRooms() {
        return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate()).toList();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        title(g, "CSGO  /  管理控制台");
        restoreCreateStep();
        if (createStep > 0) {
            section(g, "创建地图", left + 18, top + 54, innerRight() - (left + 18));
            panel(g, left + 24, top + 78, left + panelWidth - 32, top + 360, PANEL_SOFT);
            text(g, "地图ID必须是小写字母、数字、下划线或短横线。", left + 330, top + 100, MUTED);
            text(g, "进度: " + (CsgoBuyClientState.draftChecklist().isBlank()
                    ? "尚未开始，先点确认草稿" : CsgoBuyClientState.draftChecklist()), left + 330, top + 124, AMBER);
            text(g, "上次保存: " + CsgoBuyClientState.adminDraftLastPoint() + " "
                    + CsgoBuyClientState.adminDraftLastCoordinate(), left + 330, top + 148, TEXT);
            text(g, "点位后关闭GUI，点方块，聊天输入 确认 保存。", left + 330, top + 172, MUTED);
            text(g, "重新编辑时第一次保存T/CT出生会覆盖旧点，再点则追加。T/CT出生点就是购买区。", left + 330, top + 196, DIM);
            text(g, "默认计时 冻结15s / 回合115s / C4 40s，可用 /csgo admin draft timings 改。", left + 330, top + 220, MUTED);
            status(g);
            renderWidgets(g, mouseX, mouseY, partialTick);
            return;
        }
        section(g, "地图模板", left + 18, top + 54, (left + panelWidth - 340) - (left + 18));
        section(g, "管理动作", left + panelWidth - 324, top + 54, innerRight() - (left + panelWidth - 324));
        if (!CsgoBuyClientState.isAdmin()) {
            text(g, "当前账号没有 csgo.admin 权限。", left + 28, top + 108, RED);
            text(g, "管理员界面会保持只读。", left + 28, top + 130, MUTED);
        }
        List<CsgoBuyClientState.RoomEntry> templates = templates();
        List<CsgoBuyClientState.RoomEntry> liveRooms = liveRooms();
        if (templates.isEmpty() && liveRooms.isEmpty()) {
            text(g, "暂无地图。点击右上角创建地图，保存点位后必须点发布地图才会写入数据库。", left + 28, top + 108, MUTED);
        }
        int y = top + 84;
        int row = 0;
        for (int i = 0; i < templates.size() && row < 4; i++, row++) {
            CsgoBuyClientState.RoomEntry room = templates.get(i);
            int rowY = y + row * 42;
            panel(g, left + 18, rowY, left + panelWidth - 340, rowY + 32, PANEL_SOFT);
            g.fill(left + 18, rowY + 4, left + 22, rowY + 28, BLUE);
            text(g, ("MAP_DRAFT".equals(room.state()) ? "未发布草稿  " : "已发布模板  ") + room.id(), left + 32, rowY + 7, TEXT);
            text(g, "地图: " + room.map() + " / " + room.mode(), left + 32, rowY + 20, MUTED);
        }
        for (int i = 0; i < liveRooms.size() && row < 7; i++, row++) {
            CsgoBuyClientState.RoomEntry room = liveRooms.get(i);
            int rowY = y + row * 42;
            panel(g, left + 18, rowY, left + panelWidth - 260, rowY + 32, PANEL_SOFT);
            g.fill(left + 18, rowY + 4, left + 22, rowY + 28, room.joinable() ? GREEN : AMBER);
            text(g, room.name(), left + 32, rowY + 7, TEXT);
            text(g, "房间: " + room.state() + " / " + room.players() + "/" + room.maxPlayers(), left + 32, rowY + 20, MUTED);
        }
        text(g, "管理员只负责地图模板、点位、边界、发布和删除；玩家房间由玩家大厅创建。", left + 18, top + panelHeight - 44, DIM);
        renderWidgets(g, mouseX, mouseY, partialTick);
        status(g);
    }
}
