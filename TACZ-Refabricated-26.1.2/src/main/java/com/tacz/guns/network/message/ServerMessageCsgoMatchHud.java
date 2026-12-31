package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.XaeroArenaAdapter;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ServerMessageCsgoMatchHud implements FabricPacket {
    public static final int PROTOCOL = 2;
    private static final int MAX_FACES = 10;
    public static final PacketType<ServerMessageCsgoMatchHud> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_match_hud"),
            ServerMessageCsgoMatchHud::new);

    private final boolean active;
    private final boolean tdm;
    private final String phase;
    private final int roundNumber;
    private final int tScore;
    private final int ctScore;
    private final int winTarget;
    private final int secondsLeft;
    private final boolean bombPlanted;
    private final List<CsgoMatchHudState.Face> terrorists;
    private final List<CsgoMatchHudState.Face> counterTerrorists;

    public ServerMessageCsgoMatchHud(FriendlyByteBuf buf) {
        int protocol = buf.readVarInt();
        if (protocol != 1 && protocol != PROTOCOL) {
            this.active = false;
            this.tdm = false;
            this.phase = "";
            this.roundNumber = 0;
            this.tScore = 0;
            this.ctScore = 0;
            this.winTarget = 0;
            this.secondsLeft = 0;
            this.bombPlanted = false;
            this.terrorists = List.of();
            this.counterTerrorists = List.of();
            if (buf.isReadable()) buf.skipBytes(buf.readableBytes());
            return;
        }
        this.active = buf.readBoolean();
        this.tdm = buf.readBoolean();
        this.phase = buf.readUtf(32);
        this.roundNumber = buf.readVarInt();
        this.tScore = buf.readVarInt();
        this.ctScore = buf.readVarInt();
        this.winTarget = buf.readVarInt();
        this.secondsLeft = buf.readVarInt();
        this.bombPlanted = buf.readBoolean();
        this.terrorists = readFaces(buf, protocol >= 2);
        this.counterTerrorists = readFaces(buf, protocol >= 2);
    }

    private static List<CsgoMatchHudState.Face> readFaces(FriendlyByteBuf buf, boolean hasBombField) {
        int count = Math.min(MAX_FACES, buf.readVarInt());
        List<CsgoMatchHudState.Face> faces = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID id = new UUID(buf.readLong(), buf.readLong());
            String name = buf.readUtf(16);
            boolean alive = buf.readBoolean();
            boolean hasBomb = hasBombField && buf.readBoolean();
            faces.add(new CsgoMatchHudState.Face(id, name, alive, hasBomb));
        }
        return faces;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(PROTOCOL);
        buf.writeBoolean(active);
        buf.writeBoolean(tdm);
        buf.writeUtf(phase == null ? "" : phase, 32);
        buf.writeVarInt(roundNumber);
        buf.writeVarInt(tScore);
        buf.writeVarInt(ctScore);
        buf.writeVarInt(winTarget);
        buf.writeVarInt(secondsLeft);
        buf.writeBoolean(bombPlanted);
        writeFaces(buf, terrorists);
        writeFaces(buf, counterTerrorists);
    }

    private static void writeFaces(FriendlyByteBuf buf, List<CsgoMatchHudState.Face> faces) {
        int count = Math.min(MAX_FACES, faces == null ? 0 : faces.size());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            CsgoMatchHudState.Face face = faces.get(i);
            buf.writeLong(face.id().getMostSignificantBits());
            buf.writeLong(face.id().getLeastSignificantBits());
            buf.writeUtf(face.name() == null ? "" : face.name(), 16);
            buf.writeBoolean(face.alive());
            buf.writeBoolean(face.hasBomb());
        }
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        // A C4 of the last match must not lie in the next one: who leaves is not told what becomes of it.
        boolean before = CsgoMatchHudState.matchActive();
        if (active != before) com.tacz.guns.client.bridge.BridgeBombClient.clear();
        // Whoever leaves while the end page counts down is home already: it must not come back after the chat.
        if (before && !active) com.tacz.guns.csgo.client.CsgoMatchEndScreen.leftField();
        // Whoever waits in the lobby is in the match now. In the match the same page can be opened again.
        var client = net.minecraft.client.Minecraft.getInstance();
        var screen = com.tacz.guns.client.compat.TaczClientAccess.screen(client);
        if (active && !before && (screen instanceof com.tacz.guns.csgo.client.CsgoLobbyScreen || screen instanceof com.tacz.guns.csgo.client.CsgoRulesScreen
                || screen instanceof com.tacz.guns.csgo.client.CsgoCrosshairScreen)) {
            com.tacz.guns.client.compat.TaczClientAccess.setScreen(client, null);
        }
        CsgoMatchHudState.apply(active, tdm, phase, roundNumber, tScore, ctScore, winTarget,
                secondsLeft, bombPlanted, terrorists, counterTerrorists);
        CsgoBuyClientState.setEnemyRadarAllowed(!active);
        if (active) {
            XaeroArenaAdapter.reapply();
        } else {
            CsgoBuyClientState.clear();
        }
    }
}
