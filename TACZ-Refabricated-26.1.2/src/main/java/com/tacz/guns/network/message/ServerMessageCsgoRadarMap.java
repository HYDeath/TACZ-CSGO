package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoRadarMap;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** The floor plan of a map for the radar, sent once. */
public final class ServerMessageCsgoRadarMap implements FabricPacket {
    private static final int PROTOCOL = 1;
    public static final PacketType<ServerMessageCsgoRadarMap> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_radar_map"), ServerMessageCsgoRadarMap::new);

    private final int protocol;
    private final int version;
    private final byte[] packed;

    public ServerMessageCsgoRadarMap(FriendlyByteBuf buf) {
        protocol = buf.readUnsignedByte();
        version = protocol == PROTOCOL ? buf.readInt() : 0;
        packed = new byte[buf.readableBytes()];
        buf.readBytes(packed);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeByte(protocol);
        if (protocol == PROTOCOL) buf.writeInt(version);
        buf.writeBytes(packed);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        if (protocol == PROTOCOL) CsgoRadarMap.receive(version, packed);
    }
}
