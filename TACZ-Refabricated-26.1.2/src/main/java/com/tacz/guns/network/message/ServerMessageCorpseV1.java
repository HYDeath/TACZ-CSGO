package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.BridgeCorpseClient;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.UUID;

public final class ServerMessageCorpseV1 implements FabricPacket {
    public static final PacketType<ServerMessageCorpseV1> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_corpse_v1"),
            ServerMessageCorpseV1::new);

    private final int protocol;
    private final int operation;
    private final UUID roomId;
    private final String roundId;
    private final UUID victimId;
    private final double x;
    private final double y;
    private final double z;
    private final float yaw;

    public ServerMessageCorpseV1(FriendlyByteBuf buf) {
        protocol = buf.readVarInt();
        operation = buf.readVarInt();
        roomId = buf.readUUID();
        roundId = buf.readUtf(256);
        victimId = buf.readUUID();
        x = buf.readDouble();
        y = buf.readDouble();
        z = buf.readDouble();
        yaw = buf.readFloat();
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(protocol);
        buf.writeVarInt(operation);
        buf.writeUUID(roomId);
        buf.writeUtf(roundId, 256);
        buf.writeUUID(victimId);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeFloat(yaw);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        BridgeCorpseClient.apply(protocol, operation, roomId, roundId, victimId, x, y, z, yaw);
    }
}
