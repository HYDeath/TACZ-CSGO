package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** In a match: the pin of the grenade in the hand is out, or no longer. Others see the arm go back. */
public final class ClientMessageCsgoPin implements FabricPacket {
    public static final PacketType<ClientMessageCsgoPin> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_csgo_pin"),
            ClientMessageCsgoPin::new);

    private final boolean out;

    public ClientMessageCsgoPin(boolean out) {
        this.out = out;
    }

    public ClientMessageCsgoPin(FriendlyByteBuf buf) {
        this(buf.readBoolean());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(out);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
