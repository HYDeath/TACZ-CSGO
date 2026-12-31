package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.LinkedHashMap;
import java.util.Map;

/** What a kill with each gun and knife of the shop pays. Comes after the snapshot of the shop when it changed. */
public final class ServerMessageCsgoShopDetails implements FabricPacket {
    private static final int PROTOCOL = 1;
    private static final int MAX_ENTRIES = 96;
    public static final PacketType<ServerMessageCsgoShopDetails> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_shop_details"), ServerMessageCsgoShopDetails::new);

    private final Map<String, Integer> killRewards;

    public ServerMessageCsgoShopDetails(FriendlyByteBuf buf) {
        Map<String, Integer> read = new LinkedHashMap<>();
        if (buf.readVarInt() == PROTOCOL) {
            for (int left = Math.min(MAX_ENTRIES, buf.readVarInt()); left > 0; left--) read.put(buf.readUtf(256), buf.readVarInt());
        }
        this.killRewards = Map.copyOf(read);
        buf.skipBytes(buf.readableBytes());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(PROTOCOL);
        buf.writeVarInt(killRewards.size());
        killRewards.forEach((id, money) -> {
            buf.writeUtf(id, 256);
            buf.writeVarInt(money);
        });
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        CsgoMatchDetails.applyRewards(killRewards);
    }
}
