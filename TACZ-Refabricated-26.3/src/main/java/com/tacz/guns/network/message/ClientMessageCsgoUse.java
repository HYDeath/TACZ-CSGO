package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** In a match: the use key on something that lies there. The server decides whether it is taken up or swapped. */
public final class ClientMessageCsgoUse implements FabricPacket {
    public static final PacketType<ClientMessageCsgoUse> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_csgo_use"),
            ClientMessageCsgoUse::new);

    private final int entity;

    public ClientMessageCsgoUse(int entity) {
        this.entity = entity;
    }

    public ClientMessageCsgoUse(FriendlyByteBuf buf) {
        this(buf.readInt());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeInt(entity);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
