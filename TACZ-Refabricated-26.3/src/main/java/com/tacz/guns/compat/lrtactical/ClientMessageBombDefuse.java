package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.networking.v1.PacketSender;

/** C2S request to begin defusing the planted LR Tactical C4. */
public final class ClientMessageBombDefuse implements FabricPacket {
    public static final PacketType<ClientMessageBombDefuse> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_bomb_defuse"),
            ClientMessageBombDefuse::new);

    public ClientMessageBombDefuse() {}
    public ClientMessageBombDefuse(FriendlyByteBuf buf) {}

    @Override
    public void write(FriendlyByteBuf buf) {}

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
