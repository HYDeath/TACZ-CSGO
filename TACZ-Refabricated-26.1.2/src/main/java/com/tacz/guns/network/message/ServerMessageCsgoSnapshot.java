package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoAdminScreen;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoBuyScreen;
import com.tacz.guns.csgo.client.CsgoLobbyScreen;
import com.tacz.guns.csgo.client.CsgoToastOverlay;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class ServerMessageCsgoSnapshot implements FabricPacket {
   private static final int MAX_STRING_LENGTH = 256;
   private static final int MAX_ENTRIES = 96;
   public static final int SNAPSHOT_PROTOCOL = 3;
   public static final PacketType<ServerMessageCsgoSnapshot> TYPE = PacketType.create(
      Identifier.fromNamespaceAndPath("tacz", "s2c_csgo_snapshot"), ServerMessageCsgoSnapshot::new
   );
   private boolean protocolMismatch;
   private final boolean inMatch;
   private final boolean canBuy;
   private final boolean admin;
   private final boolean openRequested;
   private final int balance;
   private final String roundId;
   private final String message;
   private final String view;
   private final List<CsgoBuyClientState.Entry> entries;
   private final List<CsgoBuyClientState.RoomEntry> rooms;
   private final String draftChecklist;

   public ServerMessageCsgoSnapshot(FriendlyByteBuf buf) {
      int protocol = buf.readVarInt();
      if (protocol != 3) {
         this.protocolMismatch = true;
         if (buf.isReadable()) {
            buf.skipBytes(buf.readableBytes());
         }

         this.inMatch = false;
         this.canBuy = false;
         this.admin = false;
         this.openRequested = true;
         this.balance = 0;
         this.roundId = "";
         this.message = "客户端与服务端版本不一致，请更新枪械MOD";
         this.view = "lobby";
         this.entries = new ArrayList<>();
         this.rooms = new ArrayList<>();
         this.draftChecklist = "";
      } else {
         this.inMatch = buf.readBoolean();
         this.canBuy = buf.readBoolean();
         this.admin = buf.readBoolean();
         this.openRequested = buf.readBoolean();
         this.balance = buf.readVarInt();
         this.roundId = buf.readUtf(256);
         this.message = buf.readUtf(256);
         this.view = buf.readUtf(256);
         int entryCount = Math.min(96, buf.readVarInt());
         this.entries = new ArrayList<>(entryCount);

         for (int i = 0; i < entryCount; i++) {
            this.entries.add(new CsgoBuyClientState.Entry(buf.readUtf(256), buf.readUtf(256), buf.readUtf(256), buf.readVarInt(), buf.readBoolean()));
         }

         int roomCount = Math.min(96, buf.readVarInt());
         this.rooms = new ArrayList<>(roomCount);

         for (int i = 0; i < roomCount; i++) {
            this.rooms
               .add(
                  new CsgoBuyClientState.RoomEntry(
                     buf.readUtf(256),
                     buf.readUtf(256),
                     buf.readUtf(256),
                     buf.readUtf(256),
                     buf.readVarInt(),
                     buf.readVarInt(),
                     buf.readVarInt(),
                     buf.readVarInt(),
                     buf.readBoolean(),
                     buf.readBoolean(),
                     buf.readBoolean(),
                     buf.readUtf(256),
                     buf.readLong(),
                     buf.readBoolean(),
                     buf.readBoolean(),
                     buf.readBoolean(),
                     buf.readBoolean(),
                     buf.readVarInt(),
                     buf.readBoolean()
                  )
               );
         }

         this.draftChecklist = buf.isReadable() ? buf.readUtf(256) : "";
      }
   }

   @Override
   public void write(FriendlyByteBuf buf) {
      buf.writeVarInt(3);
      buf.writeBoolean(this.inMatch);
      buf.writeBoolean(this.canBuy);
      buf.writeBoolean(this.admin);
      buf.writeBoolean(this.openRequested);
      buf.writeVarInt(this.balance);
      buf.writeUtf(this.roundId, 256);
      buf.writeUtf(this.message, 256);
      buf.writeUtf(this.view, 256);
      int entryCount = Math.min(96, this.entries.size());
      buf.writeVarInt(entryCount);

      for (int i = 0; i < entryCount; i++) {
         CsgoBuyClientState.Entry entry = this.entries.get(i);
         buf.writeUtf(entry.id(), 256);
         buf.writeUtf(entry.name(), 256);
         buf.writeUtf(entry.category(), 256);
         buf.writeVarInt(entry.price());
         buf.writeBoolean(entry.available());
      }

      int roomCount = Math.min(96, this.rooms.size());
      buf.writeVarInt(roomCount);

      for (int i = 0; i < roomCount; i++) {
         CsgoBuyClientState.RoomEntry room = this.rooms.get(i);
         buf.writeUtf(room.id(), 256);
         buf.writeUtf(room.name(), 256);
         buf.writeUtf(room.map(), 256);
         buf.writeUtf(room.state(), 256);
         buf.writeVarInt(room.players());
         buf.writeVarInt(room.maxPlayers());
         buf.writeVarInt(room.tPlayers());
         buf.writeVarInt(room.ctPlayers());
         buf.writeBoolean(room.joinable());
         buf.writeBoolean(room.member());
         buf.writeBoolean(room.owner());
         buf.writeUtf(room.mode(), 256);
         buf.writeLong(room.stakeAmount());
         buf.writeBoolean(room.officialReward());
         buf.writeBoolean(room.allowMidJoin());
         buf.writeBoolean(room.allowSpectate());
         buf.writeBoolean(room.friendlyFire());
         buf.writeVarInt(room.winTarget());
         buf.writeBoolean(room.isTemplate());
      }

      buf.writeUtf(this.draftChecklist == null ? "" : this.draftChecklist, 256);
   }

   @Override
   public PacketType<?> getType() {
      return TYPE;
   }

   @Environment(EnvType.CLIENT)
   public void handle(LocalPlayer player, PacketSender responseSender) {
      if (this.protocolMismatch) {
         GunMod.LOGGER
            .error("CSGO snapshot protocol mismatch — client expects {} but server sent a different version. Update the gun MOD to match the server build.", 3);
         if (player != null) {
            player.sendSystemMessage(Component.literal("§c[CSGO] 客户端枪械MOD版本与服务端不一致，请安装最新客户端。"));
         }
      } else {
         CsgoBuyClientState.setState(this.inMatch, this.canBuy, this.balance, this.roundId);
         CsgoBuyClientState.setEnemyRadarAllowed(!this.inMatch);
         CsgoBuyClientState.setAdmin(this.admin);
         CsgoBuyClientState.setView(this.view);
         CsgoBuyClientState.message(this.message);
         CsgoToastOverlay.pushFromSnapshot(this.message);
         CsgoBuyClientState.setEntries(this.entries);
         CsgoBuyClientState.setRooms(this.rooms);
         CsgoBuyClientState.setDraftChecklist(this.draftChecklist);
         Minecraft minecraft = Minecraft.getInstance();
         if (this.openRequested) {
            if ("buy".equals(this.view)) {
               if (minecraft.screen instanceof CsgoBuyScreen screen) {
                  screen.rebuild();
               } else {
                  minecraft.setScreen(new CsgoBuyScreen());
               }
            } else if ("admin".equals(this.view) && this.admin) {
               if (minecraft.screen instanceof CsgoAdminScreen screen) {
                  screen.rebuild();
               } else {
                  minecraft.setScreen(new CsgoAdminScreen());
               }
            } else if (minecraft.screen instanceof CsgoLobbyScreen screen) {
               screen.rebuild();
            } else {
               minecraft.setScreen(new CsgoLobbyScreen());
            }
         } else if (this.inMatch && !this.openRequested && minecraft.screen instanceof CsgoLobbyScreen) {
            minecraft.setScreen(null);
         } else {
            if ("buy".equals(this.view) && minecraft.screen instanceof CsgoBuyScreen screen) {
               screen.rebuild();
            } else if ("admin".equals(this.view) && minecraft.screen instanceof CsgoAdminScreen screen) {
               screen.rebuild();
            } else if (minecraft.screen instanceof CsgoLobbyScreen screen) {
               screen.rebuild();
            }
         }
      }
   }
}
