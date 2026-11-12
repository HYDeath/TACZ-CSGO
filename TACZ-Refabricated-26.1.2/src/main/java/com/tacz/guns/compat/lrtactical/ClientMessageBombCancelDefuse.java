package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** C2S: player released hold-to-defuse. */
public final class ClientMessageBombCancelDefuse implements FabricPacket {
    public static final PacketType<ClientMessageBombCancelDefuse> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_bomb_cancel_defuse"),
            ClientMessageBombCancelDefuse::new);

    public ClientMessageBombCancelDefuse() {}
    public ClientMessageBombCancelDefuse(FriendlyByteBuf buf) {}

    @Override
    public void write(FriendlyByteBuf buf) {}

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
