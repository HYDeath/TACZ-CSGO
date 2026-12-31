package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** In a match: which line of the radio the own side is to read. The words themselves are never sent. */
public final class ClientMessageCsgoRadio implements FabricPacket {
    public static final PacketType<ClientMessageCsgoRadio> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_csgo_radio"), ClientMessageCsgoRadio::new);

    private final int line;

    /** @param line 0 to 7 before a round, 8 to 15 in it */
    public ClientMessageCsgoRadio(int line) { this.line = line; }

    public ClientMessageCsgoRadio(FriendlyByteBuf buf) { this(buf.readUnsignedByte()); }

    @Override
    public void write(FriendlyByteBuf buf) { buf.writeByte(line); }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {}
}
