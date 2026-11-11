package com.tacz.guns.csgo.client;

import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

public final class CsgoLobbyScreen extends CsgoPanelScreen {
   private CsgoLobbyScreen.Page page = CsgoLobbyScreen.Page.ROOMS;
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
   private static final String[] MODES = new String[]{"DEFUSAL", "TEAM_DEATHMATCH"};
   private static final String[] MODE_LABELS = new String[]{"爆破", "团队"};
   private static final int[] SIZES = new int[]{2, 4, 10, 16, 20};
   private static final int[] DEFUSAL_TARGETS = new int[]{8, 13, 16};
   private static final int[] TDM_TARGETS = new int[]{50, 100, 150, 200};
   private static final long[] STAKES = new long[]{0L, 100L, 500L, 1000L};

   public CsgoLobbyScreen() {
      super("CSGO tactical desk");
   }

   @Override
   protected void addPanelWidgets() {
      if (!this.requested) {
         this.requested = true;
         this.request("lobby");
      }

      if (CsgoBuyClientState.isAdmin()) {
         this.headerButton(88, "管理", () -> this.minecraft.setScreen(new CsgoAdminScreen()));
      }

      this.headerButton(74, "刷新", () -> this.request("lobby"));
      this.headerButton(80, "创建房间", () -> {
         this.editing = false;
         this.page = CsgoLobbyScreen.Page.CREATE;
         this.ensureRoomName();
         this.rebuild();
      });
      this.applyCreateResult();
      if (this.page == CsgoLobbyScreen.Page.CREATE) {
         this.addCreateWidgets();
      } else if (this.currentRoom() != null) {
         this.addRoomWidgets(this.currentRoom());
      } else {
         this.addRoomListWidgets();
      }
   }

   @Override
   public void tick() {
      if (this.page != CsgoLobbyScreen.Page.CREATE) {
         super.tick();
      }
   }

   private void addRoomListWidgets() {
      List<CsgoBuyClientState.RoomEntry> rooms = this.playerRooms();

      for (int i = 0; i < rooms.size() && i < 6; i++) {
         CsgoBuyClientState.RoomEntry room = rooms.get(i);
         int rowY = 88 + i * 48;
         this.buttonD(702, rowY + 8, 88, 22, "进入房间", () -> {
            this.request("join_room", room.id());
            this.page = CsgoLobbyScreen.Page.ROOM;
         }).active = room.joinable();
         if (room.allowSpectate()) {
            this.buttonD(798, rowY + 8, 88, 22, "观战", () -> this.request("spectate", room.id()));
         }
      }
   }

   private void addRoomWidgets(CsgoBuyClientState.RoomEntry room) {
      this.buttonD(30, 214, 98, 24, "加入潜伏者", () -> this.request("team_t"));
      this.buttonD(140, 214, 98, 24, "加入保卫者", () -> this.request("team_ct"));
      this.buttonD(250, 214, 78, 24, "准备", () -> this.request("ready")).active = "LOBBY".equals(room.state());
      this.buttonD(340, 214, 78, 24, "退出房间", () -> {
         this.request("leave");
         this.page = CsgoLobbyScreen.Page.ROOMS;
      });
      this.buttonD(430, 214, 78, 24, "开始", () -> this.request("start")).active = room.owner() && "LOBBY".equals(room.state());
      this.buttonD(520, 214, 98, 24, "编辑规则", () -> this.beginEdit(room)).active = room.owner() && "LOBBY".equals(room.state());
      if (room.stakeAmount() > 0L) {
         this.buttonD(30, 248, 110, 24, "确认押注", () -> this.request("stake_confirm")).active = "LOBBY".equals(room.state());
         this.buttonD(150, 248, 110, 24, "撤销押注", () -> this.request("stake_cancel")).active = "LOBBY".equals(room.state());
      }
   }

   private void addCreateWidgets() {
      int x = this.sx(42);
      int y = this.sy(112);
      this.ensureRoomName();
      this.roomNameBox = new EditBox(this.font, x, y, this.sw(310), this.sh(22), Component.literal("房间名"));
      this.roomNameBox.setValue(this.roomName);
      this.roomNameBox.setResponder(value -> this.roomName = value);
      this.addRenderableWidget(this.roomNameBox);
      this.buttonD(42, 146, 142, 24, "地图: " + this.selectedMapName(), () -> {
         this.cycleMap();
         this.rebuild();
      });
      this.buttonD(42, 180, 142, 24, "模式: " + MODE_LABELS[this.modeIndex], () -> {
         this.modeIndex = (this.modeIndex + 1) % MODES.length;
         this.targetIndex = 0;
         this.rebuild();
      });
      this.buttonD(42, 214, 142, 24, "人数: " + SIZES[this.sizeIndex] / 2 + "v" + SIZES[this.sizeIndex] / 2, () -> {
         this.sizeIndex = (this.sizeIndex + 1) % SIZES.length;
         this.rebuild();
      });
      this.buttonD(210, 146, 142, 24, "目标: " + this.selectedTarget(), () -> {
         this.targetIndex = (this.targetIndex + 1) % this.targets().length;
         this.rebuild();
      });
      this.buttonD(210, 180, 142, 24, STAKES[this.stakeIndex] == 0L ? "赌注: 官方奖励" : "赌注: " + STAKES[this.stakeIndex], () -> {
         this.stakeIndex = (this.stakeIndex + 1) % STAKES.length;
         if (STAKES[this.stakeIndex] > 0L) {
            this.midJoinIndex = 1;
         }

         this.rebuild();
      });
      this.buttonD(210, 214, 142, 24, this.friendlyFireIndex == 0 ? "友伤: 关闭" : "友伤: 开启", () -> {
         this.friendlyFireIndex = 1 - this.friendlyFireIndex;
         this.rebuild();
      });
      this.buttonD(42, 248, 142, 24, this.midJoinIndex == 0 && STAKES[this.stakeIndex] == 0L ? "中途加入: 允许" : "中途加入: 禁止", () -> {
         if (STAKES[this.stakeIndex] <= 0L) {
            this.midJoinIndex = 1 - this.midJoinIndex;
            this.rebuild();
         }
      }).active = STAKES[this.stakeIndex] == 0L;
      this.buttonD(210, 248, 142, 24, this.spectateIndex == 1 ? "观战: 允许" : "观战: 禁止", () -> {
         this.spectateIndex = 1 - this.spectateIndex;
         this.rebuild();
      });
      this.buttonD(42, 294, 120, 26, this.editing ? "确认修改" : "确认创建", () -> {
         if (this.editing || !this.mapTemplates().isEmpty()) {
            if (this.editing) {
               this.pendingUpdate = true;
               this.request("update_room", this.payload());
            } else {
               this.pendingCreate = true;
               this.request("create_room", this.payload());
            }
         }
      }).active = this.editing || !this.mapTemplates().isEmpty();
      this.buttonD(178, 294, 88, 26, "返回", () -> {
         this.page = this.editing ? CsgoLobbyScreen.Page.ROOM : CsgoLobbyScreen.Page.ROOMS;
         this.editing = false;
         this.pendingCreate = false;
         this.pendingUpdate = false;
         this.rebuild();
      });
   }

   private String payload() {
      String id = this.editing && this.currentRoom() != null
         ? this.currentRoom().id()
         : sanitize(this.roomName.isBlank() ? "room" + Math.abs(System.nanoTime() % 10000L) : this.roomName);
      return id
         + "|"
         + this.roomName
         + "|"
         + MODES[this.modeIndex]
         + "|"
         + Math.min(2, SIZES[this.sizeIndex])
         + "|"
         + SIZES[this.sizeIndex]
         + "|"
         + this.selectedTarget()
         + "|"
         + STAKES[this.stakeIndex]
         + "|"
         + (this.friendlyFireIndex == 1)
         + "|"
         + (this.midJoinIndex == 0)
         + "|"
         + (this.spectateIndex == 1)
         + "|"
         + this.selectedMapId();
   }

   private List<CsgoBuyClientState.RoomEntry> mapTemplates() {
      return CsgoBuyClientState.rooms().stream().filter(room -> room.isTemplate() && !"MAP_DRAFT".equals(room.state())).toList();
   }

   private List<CsgoBuyClientState.RoomEntry> playerRooms() {
      return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate()).toList();
   }

   private void cycleMap() {
      List<CsgoBuyClientState.RoomEntry> maps = this.mapTemplates();
      if (!maps.isEmpty()) {
         this.mapIndex = (this.mapIndex + 1) % maps.size();
      }
   }

   private String selectedMapId() {
      List<CsgoBuyClientState.RoomEntry> maps = this.mapTemplates();
      return maps.isEmpty() ? "world" : maps.get(Math.min(this.mapIndex, maps.size() - 1)).id();
   }

   private String selectedMapName() {
      List<CsgoBuyClientState.RoomEntry> maps = this.mapTemplates();
      return maps.isEmpty() ? "默认世界" : maps.get(Math.min(this.mapIndex, maps.size() - 1)).name();
   }

   private int[] targets() {
      return this.modeIndex == 1 ? TDM_TARGETS : DEFUSAL_TARGETS;
   }

   private int selectedTarget() {
      int[] values = this.targets();
      return values[Math.min(this.targetIndex, values.length - 1)];
   }

   private void ensureRoomName() {
      if (this.roomName.isBlank()) {
         this.roomName = "房间" + Math.abs(System.nanoTime() % 10000L);
      }
   }

   private void beginEdit(CsgoBuyClientState.RoomEntry room) {
      this.editing = true;
      this.page = CsgoLobbyScreen.Page.CREATE;
      this.roomName = room.name();
      this.modeIndex = "TEAM_DEATHMATCH".equals(room.mode()) ? 1 : 0;
      this.sizeIndex = indexOf(SIZES, room.maxPlayers(), 2);
      this.targetIndex = indexOf(this.targets(), room.winTarget(), 0);
      this.stakeIndex = 0;

      for (int i = 0; i < STAKES.length; i++) {
         if (STAKES[i] == room.stakeAmount()) {
            this.stakeIndex = i;
         }
      }

      this.friendlyFireIndex = room.friendlyFire() ? 1 : 0;
      this.midJoinIndex = room.allowMidJoin() ? 0 : 1;
      this.spectateIndex = room.allowSpectate() ? 1 : 0;
      List<CsgoBuyClientState.RoomEntry> maps = this.mapTemplates();

      for (int i = 0; i < maps.size(); i++) {
         if (maps.get(i).id().equalsIgnoreCase(room.map()) || maps.get(i).map().equalsIgnoreCase(room.map())) {
            this.mapIndex = i;
            break;
         }
      }

      this.rebuild();
   }

   private static int indexOf(int[] values, int target, int fallback) {
      for (int i = 0; i < values.length; i++) {
         if (values[i] == target) {
            return i;
         }
      }

      return fallback;
   }

   private void applyCreateResult() {
      String message = CsgoBuyClientState.message();
      if (this.pendingUpdate && message.contains("规则已更新")) {
         this.pendingUpdate = false;
         this.editing = false;
         this.page = CsgoLobbyScreen.Page.ROOM;
      } else if (!this.pendingUpdate
         || !message.contains("只有")
            && !message.contains("不在")
            && !message.contains("无法")
            && !message.contains("超过")
            && !message.contains("无效")
            && !message.contains("错误")
            && !message.contains("不完整")) {
         if (this.pendingCreate && message.contains("房间已创建")) {
            this.pendingCreate = false;
            this.editing = false;
            this.page = CsgoLobbyScreen.Page.ROOM;
         } else if (this.pendingCreate
            && (
               message.contains("已存在")
                  || message.contains("失败")
                  || message.contains("错误")
                  || message.contains("不完整")
                  || message.contains("没有")
                  || message.contains("模板")
                  || message.contains("无效")
                  || message.contains("规则")
            )) {
            this.pendingCreate = false;
            this.page = CsgoLobbyScreen.Page.CREATE;
         }
      } else {
         this.pendingUpdate = false;
         this.page = CsgoLobbyScreen.Page.CREATE;
      }
   }

   private CsgoBuyClientState.RoomEntry currentRoom() {
      return CsgoBuyClientState.rooms()
         .stream()
         .filter(room -> room.member() && !room.isTemplate() && !"MAP_TEMPLATE".equals(room.state()))
         .findFirst()
         .orElseGet(() -> CsgoBuyClientState.inMatch() && !this.playerRooms().isEmpty() ? this.playerRooms().get(0) : null);
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
      super.extractRenderState(g, mouseX, mouseY, partialTick);
      this.title(g, "CSGO  /  作战大厅");
      if (this.page != CsgoLobbyScreen.Page.CREATE && (!this.pendingCreate && !this.pendingUpdate || !this.editing && this.currentRoom() != null)) {
         if (this.currentRoom() != null) {
            this.renderRoom(g, this.currentRoom());
         } else {
            this.renderRooms(g);
         }
      } else {
         this.renderCreate(g);
      }

      this.renderWidgets(g, mouseX, mouseY, partialTick);
      this.status(g);
   }

   private void renderRooms(GuiGraphicsExtractor g) {
      this.section(g, "房间列表", this.sx(18), this.sy(58), this.sx(680) - this.sx(18));
      this.section(g, "操作", this.sx(702), this.sy(58), this.innerRight() - this.sx(702));
      List<CsgoBuyClientState.RoomEntry> rooms = this.playerRooms();
      if (rooms.isEmpty()) {
         this.text(g, "暂无玩家房间。点击创建房间并选择地图。", this.sx(28), this.sy(120), -7694427);
         this.text(g, "玩家房间重启后不会保留；已发布的地图模板会保留，可再开房间。", this.sx(28), this.sy(142), -11378578);
      }

      for (int i = 0; i < rooms.size() && i < 6; i++) {
         this.renderRoomRow(g, rooms.get(i), 88 + i * 48);
      }
   }

   private void renderRoom(GuiGraphicsExtractor g, CsgoBuyClientState.RoomEntry room) {
      this.section(g, "房间规则", this.sx(18), this.sy(58), this.sx(438) - this.sx(18));
      this.section(g, "阵营", this.sx(462), this.sy(58), this.innerRight() - this.sx(462));
      this.panel(g, this.sx(24), this.sy(84), this.sx(438), this.sy(190), -434691797);
      this.panel(g, this.sx(462), this.sy(84), this.sx(890), this.sy(190), -434691797);
      this.text(g, room.name() + " / " + label(room.mode()) + (room.owner() ? " / 你是房主" : ""), this.sx(42), this.sy(98), -1577228);
      this.text(g, "地图: " + room.map() + "    状态: " + room.state(), this.sx(42), this.sy(118), -7694427);
      this.text(g, "人数: " + room.players() + "/" + room.maxPlayers() + "    目标: " + room.winTarget(), this.sx(42), this.sy(138), -1577228);
      this.text(g, room.stakeAmount() == 0L ? "奖励: 官方默认奖励" : "玩家赌约: " + room.stakeAmount() + "（大厅确认押注后才能开赛）", this.sx(42), this.sy(158), -15801);
      this.text(
         g,
         "友伤: " + yes(room.friendlyFire()) + "    中途加入: " + yes(room.allowMidJoin()) + "    观战: " + yes(room.allowSpectate()),
         this.sx(42),
         this.sy(176),
         -11378578
      );
      this.text(g, "潜伏者: " + room.tPlayers(), this.sx(486), this.sy(108), -1741973);
      this.text(g, "保卫者: " + room.ctPlayers(), this.sx(486), this.sy(132), -9324545);
      this.text(g, "先进房间再选阵营。房主点开始会自动准备。", this.sx(486), this.sy(158), -7694427);
   }

   private void renderCreate(GuiGraphicsExtractor g) {
      this.section(g, this.editing ? "编辑规则" : "创建房间", this.sx(18), this.sy(58), this.sx(390) - this.sx(18));
      this.section(g, "预览", this.sx(410), this.sy(58), this.innerRight() - this.sx(410));
      this.panel(g, this.sx(24), this.sy(86), this.sx(390), this.sy(350), -434691797);
      this.panel(g, this.sx(410), this.sy(86), this.sx(890), this.sy(262), -434691797);
      this.text(g, "地图: " + this.selectedMapName(), this.sx(430), this.sy(112), -7694427);
      this.text(g, "模式: " + MODE_LABELS[this.modeIndex], this.sx(430), this.sy(138), -1577228);
      this.text(g, "人数: " + SIZES[this.sizeIndex] / 2 + "v" + SIZES[this.sizeIndex] / 2, this.sx(430), this.sy(164), -1577228);
      this.text(g, (this.modeIndex == 1 ? "击杀目标: " : "胜利回合: ") + this.selectedTarget(), this.sx(430), this.sy(190), -1577228);
      this.text(g, STAKES[this.stakeIndex] == 0L ? "奖励: 官方默认奖励" : "玩家赌约: " + STAKES[this.stakeIndex], this.sx(430), this.sy(216), -15801);
      this.text(g, "赌注详细物品/尘枢珠确认在房间内准备阶段处理。", this.sx(430), this.sy(242), -7694427);
      this.text(g, this.modeIndex == 1 ? "计时 冻结10s / 对局10分钟" : "计时 冻结15s / 回合115s / C4 40s", this.sx(430), this.sy(268), -11378578);
      if (this.pendingCreate) {
         this.text(g, "正在创建房间，等待服务器确认…", this.sx(42), this.sy(360), -15801);
      }

      if (this.pendingUpdate) {
         this.text(g, "正在保存规则，等待服务器确认…", this.sx(42), this.sy(360), -15801);
      }

      if (this.mapTemplates().isEmpty()) {
         this.text(g, "还没有已发布的地图模板，请让管理员先创建地图。", this.sx(42), this.sy(384), -1741973);
      }
   }

   private void renderRoomRow(GuiGraphicsExtractor g, CsgoBuyClientState.RoomEntry room, int designY) {
      this.panel(g, this.sx(18), this.sy(designY), this.sx(680), this.sy(designY + 38), -434691797);
      g.fill(this.sx(18), this.sy(designY + 5), this.sx(22), this.sy(designY + 33), room.joinable() ? -10104444 : -1741973);
      this.text(g, room.name() + (room.owner() ? "  房主" : (room.member() ? "  房内" : "")), this.sx(32), this.sy(designY + 8), -1577228);
      this.text(g, room.map() + " / " + label(room.mode()) + " / " + ruleLabel(room), this.sx(32), this.sy(designY + 22), -7694427);
      this.text(g, room.players() + "/" + room.maxPlayers(), this.sx(590), this.sy(designY + 8), -15801);
      this.text(g, "T " + room.tPlayers() + "   CT " + room.ctPlayers(), this.sx(590), this.sy(designY + 22), -7694427);
   }

   private static String ruleLabel(CsgoBuyClientState.RoomEntry room) {
      if (!room.joinable() && !room.allowSpectate()) {
         return "不可加入 / 不可观战";
      } else if (room.allowSpectate() && room.allowMidJoin()) {
         return "可观战 / 可中途加入";
      } else {
         return room.allowSpectate() ? "可观战" : "可中途加入";
      }
   }

   private static String sanitize(String value) {
      return value.replace('|', '_').replace(' ', '_');
   }

   private static String label(String mode) {
      return "TEAM_DEATHMATCH".equals(mode) ? "团队" : "爆破";
   }

   private static String yes(boolean value) {
      return value ? "允许" : "禁止";
   }

   private enum Page {
      ROOMS,
      CREATE,
      ROOM;
   }
}
