package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** Never sent. Listening on it tells the server that this client has csgo.c4_beep and csgo.c4_explode. */
public final class ServerMessageC4Sounds implements FabricPacket {
    public static final PacketType<ServerMessageC4Sounds> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_c4_sounds"), ServerMessageC4Sounds::new);

    public ServerMessageC4Sounds(FriendlyByteBuf buf) {
        buf.skipBytes(buf.readableBytes());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
    }
}
