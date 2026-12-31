package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/** What can be given back in the shop now, and for how much. Comes right before the snapshot of the shop. */
public final class ServerMessageCsgoRefunds implements FabricPacket {
    private static final int PROTOCOL = 1;
    public static final PacketType<ServerMessageCsgoRefunds> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_refunds"), ServerMessageCsgoRefunds::new);

    private final Map<String, Integer> refunds;

    public ServerMessageCsgoRefunds(FriendlyByteBuf buf) {
        Map<String, Integer> read = new HashMap<>();
        if (buf.readVarInt() == PROTOCOL) {
            for (int left = Math.min(96, buf.readVarInt()); left > 0; left--) read.put(buf.readUtf(256), buf.readVarInt());
        }
        this.refunds = Map.copyOf(read);
        buf.skipBytes(buf.readableBytes());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(PROTOCOL);
        buf.writeVarInt(refunds.size());
        refunds.forEach((id, amount) -> {
            buf.writeUtf(id, 256);
            buf.writeVarInt(amount);
        });
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        CsgoBuyClientState.setRefunds(refunds);
    }
}
