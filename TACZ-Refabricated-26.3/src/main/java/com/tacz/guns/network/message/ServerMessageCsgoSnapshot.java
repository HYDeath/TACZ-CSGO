package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoAdminScreen;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoBuyScreen;
import com.tacz.guns.csgo.client.CsgoLobbyScreen;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

public class ServerMessageCsgoSnapshot implements FabricPacket {
    private static final int MAX_STRING_LENGTH = 256;
    private static final int MAX_ENTRIES = 96;
    /** Bumped whenever the snapshot wire format changes. Must match Bridge's ArenaClientService.SNAPSHOT_PROTOCOL. */
    public static final int SNAPSHOT_PROTOCOL = 3;
    public static final PacketType<ServerMessageCsgoSnapshot> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_snapshot"), ServerMessageCsgoSnapshot::new);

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
        if (protocol != SNAPSHOT_PROTOCOL) {
            // Version skew: drain the buffer and flag so handle() shows a clear error
            // instead of misreading fields and corrupting the whole GUI.
            this.protocolMismatch = true;
            if (buf.isReadable()) buf.skipBytes(buf.readableBytes());
            this.inMatch = false; this.canBuy = false; this.admin = false;
            this.openRequested = true; this.balance = 0;
            this.roundId = ""; this.message = "客户端与服务端版本不一致，请更新枪械MOD"; this.view = "lobby";
            this.entries = new ArrayList<>(); this.rooms = new ArrayList<>();
            this.draftChecklist = "";
            return;
        }
        this.inMatch = buf.readBoolean();
        this.canBuy = buf.readBoolean();
        this.admin = buf.readBoolean();
        this.openRequested = buf.readBoolean();
        this.balance = buf.readVarInt();
        this.roundId = buf.readUtf(MAX_STRING_LENGTH);
        this.message = buf.readUtf(MAX_STRING_LENGTH);
        this.view = buf.readUtf(MAX_STRING_LENGTH);
        int entryCount = Math.min(MAX_ENTRIES, buf.readVarInt());
        this.entries = new ArrayList<>(entryCount);
        for (int i = 0; i < entryCount; i++) {
            entries.add(new CsgoBuyClientState.Entry(
                    buf.readUtf(MAX_STRING_LENGTH), buf.readUtf(MAX_STRING_LENGTH),
                    buf.readUtf(MAX_STRING_LENGTH), buf.readVarInt(), buf.readBoolean()));
        }
        int roomCount = Math.min(MAX_ENTRIES, buf.readVarInt());
        this.rooms = new ArrayList<>(roomCount);
        for (int i = 0; i < roomCount; i++) {
            rooms.add(new CsgoBuyClientState.RoomEntry(
                    buf.readUtf(MAX_STRING_LENGTH), buf.readUtf(MAX_STRING_LENGTH), buf.readUtf(MAX_STRING_LENGTH), buf.readUtf(MAX_STRING_LENGTH),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readUtf(MAX_STRING_LENGTH),
                    buf.readLong(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                    buf.readBoolean(), buf.readVarInt(), buf.readBoolean()));
        }
        this.draftChecklist = buf.isReadable() ? buf.readUtf(MAX_STRING_LENGTH) : "";
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(SNAPSHOT_PROTOCOL);
        buf.writeBoolean(inMatch);
        buf.writeBoolean(canBuy);
        buf.writeBoolean(admin);
        buf.writeBoolean(openRequested);
        buf.writeVarInt(balance);
        buf.writeUtf(roundId, MAX_STRING_LENGTH);
        buf.writeUtf(message, MAX_STRING_LENGTH);
        buf.writeUtf(view, MAX_STRING_LENGTH);
        int entryCount = Math.min(MAX_ENTRIES, entries.size());
        buf.writeVarInt(entryCount);
        for (int i = 0; i < entryCount; i++) {
            CsgoBuyClientState.Entry entry = entries.get(i);
            buf.writeUtf(entry.id(), MAX_STRING_LENGTH);
            buf.writeUtf(entry.name(), MAX_STRING_LENGTH);
            buf.writeUtf(entry.category(), MAX_STRING_LENGTH);
            buf.writeVarInt(entry.price());
            buf.writeBoolean(entry.available());
        }
        int roomCount = Math.min(MAX_ENTRIES, rooms.size());
        buf.writeVarInt(roomCount);
        for (int i = 0; i < roomCount; i++) {
            CsgoBuyClientState.RoomEntry room = rooms.get(i);
            buf.writeUtf(room.id(), MAX_STRING_LENGTH);
            buf.writeUtf(room.name(), MAX_STRING_LENGTH);
            buf.writeUtf(room.map(), MAX_STRING_LENGTH);
            buf.writeUtf(room.state(), MAX_STRING_LENGTH);
            buf.writeVarInt(room.players());
            buf.writeVarInt(room.maxPlayers());
            buf.writeVarInt(room.tPlayers());
            buf.writeVarInt(room.ctPlayers());
            buf.writeBoolean(room.joinable());
            buf.writeBoolean(room.member());
            buf.writeBoolean(room.owner());
            buf.writeUtf(room.mode(), MAX_STRING_LENGTH);
            buf.writeLong(room.stakeAmount());
            buf.writeBoolean(room.officialReward());
            buf.writeBoolean(room.allowMidJoin());
            buf.writeBoolean(room.allowSpectate());
            buf.writeBoolean(room.friendlyFire());
            buf.writeVarInt(room.winTarget());
            buf.writeBoolean(room.isTemplate());
        }
        buf.writeUtf(draftChecklist == null ? "" : draftChecklist, MAX_STRING_LENGTH);
    }

    @Override
    public PacketType<?> getType() { return TYPE; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        if (protocolMismatch) {
            GunMod.LOGGER.error("CSGO snapshot protocol mismatch — client expects {} but server sent a different version. Update the gun MOD to match the server build.", SNAPSHOT_PROTOCOL);
            if (player != null) player.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal("§c[CSGO] 客户端枪械MOD版本与服务端不一致，请安装最新客户端。"));
            return;
        }
        CsgoBuyClientState.setState(inMatch, canBuy, balance, roundId);
        CsgoBuyClientState.setEnemyRadarAllowed(!inMatch);
        CsgoBuyClientState.setAdmin(admin);
        CsgoBuyClientState.setView(view);
        CsgoBuyClientState.message(message);
        com.tacz.guns.csgo.client.CsgoToastOverlay.pushFromSnapshot(message);
        CsgoBuyClientState.setEntries(entries);
        CsgoBuyClientState.setRooms(rooms);
        CsgoBuyClientState.setDraftChecklist(draftChecklist);
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        if (openRequested) {
            if ("buy".equals(view)) {
                if (com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) instanceof CsgoBuyScreen screen) screen.rebuild();
                else com.tacz.guns.client.compat.TaczClientAccess.setScreen(minecraft, new CsgoBuyScreen());
            } else if ("admin".equals(view) && admin) {
                if (com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) instanceof CsgoAdminScreen screen) screen.rebuild();
                else com.tacz.guns.client.compat.TaczClientAccess.setScreen(minecraft, new CsgoAdminScreen());
            } else if (com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) instanceof CsgoLobbyScreen screen) {
                screen.rebuild();
            } else {
                com.tacz.guns.client.compat.TaczClientAccess.setScreen(minecraft, new CsgoLobbyScreen());
            }
            return;
        }
        if (inMatch && !openRequested && com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) instanceof CsgoLobbyScreen) {
            com.tacz.guns.client.compat.TaczClientAccess.setScreen(minecraft, null);
            return;
        }
        if ("buy".equals(view) && com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) instanceof CsgoBuyScreen screen) screen.rebuild();
        else if ("admin".equals(view) && com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) instanceof CsgoAdminScreen screen) screen.rebuild();
        else if (com.tacz.guns.client.compat.TaczClientAccess.screen(minecraft) instanceof CsgoLobbyScreen screen) screen.rebuild();
    }
}
