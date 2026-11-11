package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** C2S: player released hold-to-plant. */
public final class ClientMessageBombCancelPlant implements FabricPacket {
    public static final PacketType<ClientMessageBombCancelPlant> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_bomb_cancel_plant"),
            ClientMessageBombCancelPlant::new);

    public ClientMessageBombCancelPlant() {}
    public ClientMessageBombCancelPlant(FriendlyByteBuf buf) {}

    @Override
    public void write(FriendlyByteBuf buf) {}

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
