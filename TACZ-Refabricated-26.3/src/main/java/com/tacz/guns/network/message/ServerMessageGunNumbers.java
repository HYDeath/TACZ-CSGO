package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.GunNumbersClient;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/** From the server plugin: what its balance makes of the guns outside of matches. */
public class ServerMessageGunNumbers implements FabricPacket {
    public static final PacketType<ServerMessageGunNumbers> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_gun_numbers"), ServerMessageGunNumbers::new);

    private static final int VERSION = 1;
    private static final int MAX_GUNS = 4096;

    private final Map<String, GunNumbersClient.Numbers> guns = new HashMap<>();
    private float most = 20;

    public ServerMessageGunNumbers(FriendlyByteBuf buf) {
        if (buf.readVarInt() == VERSION) {
            most = buf.readFloat();
            int count = buf.readVarInt();
            for (int i = 0; i < count && i < MAX_GUNS; i++) {
                String id = buf.readUtf(256);
                float base = buf.readFloat(), minus = buf.readFloat(), body = buf.readFloat(), head = buf.readFloat();
                float bodyFactor = buf.readFloat(), headFactor = buf.readFloat(), limit = buf.readFloat(), blast = buf.readFloat();
                float headBase = buf.readFloat(), headCap = buf.readFloat();
                byte flags = buf.readByte();
                guns.put(id, new GunNumbersClient.Numbers(base, minus, body, head, bodyFactor, headFactor, limit, blast,
                        headBase, headCap, (flags & 2) != 0));
            }
        }
        // A later version may say more; what is not read would throw the player out.
        buf.skipBytes(buf.readableBytes());
    }

    /** Only the plugin sends it. */
    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(VERSION);
        buf.writeFloat(most);
        buf.writeVarInt(0);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        GunNumbersClient.set(most, guns);
    }
}
