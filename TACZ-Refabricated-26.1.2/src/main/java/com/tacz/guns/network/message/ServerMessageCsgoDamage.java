package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoDamageReport;
import com.tacz.guns.csgo.client.CsgoWatchHud;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** What the player and the enemies did to each other in the round that is over; empty as soon as the next one begins. */
public final class ServerMessageCsgoDamage implements FabricPacket {
    private static final int OF_ROUND = 1;
    /** One entry: the killer of the player, who has just died. */
    private static final int OF_DEATH = 2;
    private static final int MOST = 64;
    public static final PacketType<ServerMessageCsgoDamage> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_damage"), ServerMessageCsgoDamage::new);

    private final int kind;
    private final List<CsgoDamageReport.Entry> entries;

    public ServerMessageCsgoDamage(FriendlyByteBuf buf) {
        List<CsgoDamageReport.Entry> all = new ArrayList<>();
        kind = buf.readVarInt();
        // A newer version is not guessed at.
        if (kind == OF_ROUND || kind == OF_DEATH) {
            int count = Math.min(MOST, buf.readVarInt());
            for (int i = 0; i < count; i++) {
                all.add(new CsgoDamageReport.Entry(buf.readUUID(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
            }
        }
        buf.skipBytes(buf.readableBytes());
        entries = List.copyOf(all);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(kind);
        buf.writeVarInt(entries.size());
        for (CsgoDamageReport.Entry entry : entries) {
            buf.writeUUID(entry.enemy());
            for (int value : new int[]{entry.dealt(), entry.hits(), entry.taken(), entry.hitsTaken()}) buf.writeVarInt(value);
        }
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public List<CsgoDamageReport.Entry> entries() { return entries; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        if (kind == OF_ROUND) CsgoDamageReport.apply(entries);
        else if (kind == OF_DEATH && !entries.isEmpty()) CsgoWatchHud.blows(entries.getFirst());
    }
}
