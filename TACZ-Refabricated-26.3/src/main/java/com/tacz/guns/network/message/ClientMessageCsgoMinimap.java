package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** In a match: whether the minimap of another mod is off. The server tells the mods that listen to it. */
public final class ClientMessageCsgoMinimap implements FabricPacket {
    public static final PacketType<ClientMessageCsgoMinimap> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_csgo_minimap"),
            ClientMessageCsgoMinimap::new);

    private final boolean off;

    public ClientMessageCsgoMinimap(boolean off) {
        this.off = off;
    }

    public ClientMessageCsgoMinimap(FriendlyByteBuf buf) {
        this(buf.readBoolean());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(off);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
