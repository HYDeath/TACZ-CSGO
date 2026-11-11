package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.networking.v1.PacketSender;

/** C2S request to plant the LR Tactical C4 at the selected bomb site. */
public final class ClientMessageBombPlant implements FabricPacket {
    public static final PacketType<ClientMessageBombPlant> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_bomb_plant"),
            ClientMessageBombPlant::new);

    private final int site;

    public ClientMessageBombPlant(int site) {
        this.site = site;
    }

    public ClientMessageBombPlant(FriendlyByteBuf buf) {
        this(buf.readVarInt());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(site);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
