package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.UUID;

public final class ServerMessageSmokeVolumeV1 implements FabricPacket {
    public static final PacketType<ServerMessageSmokeVolumeV1> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_smoke_volume_v1"),
            ServerMessageSmokeVolumeV1::new);
    private final int version, operation;
    private final UUID id;
    private final double x, y, z, radius;
    private final int ageTicks, durationTicks;

    public ServerMessageSmokeVolumeV1(FriendlyByteBuf buf) {
        version = buf.readUnsignedByte();
        operation = buf.readUnsignedByte();
        id = buf.readUUID();
        x = buf.readDouble(); y = buf.readDouble(); z = buf.readDouble(); radius = buf.readDouble();
        ageTicks = buf.readInt(); durationTicks = buf.readInt();
    }

    @Override public void write(FriendlyByteBuf buf) {
        buf.writeByte(version).writeByte(operation).writeUUID(id);
        buf.writeDouble(x).writeDouble(y).writeDouble(z).writeDouble(radius);
        buf.writeInt(ageTicks).writeInt(durationTicks);
    }

    @Override public PacketType<?> getType() { return TYPE; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        SmokeVisualStore.apply(version, operation, id, x, y, z, radius, ageTicks, durationTicks);
    }
}
