package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoPings;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Somebody of the own side has pinged a place or an enemy. */
public final class ServerMessageCsgoPing implements FabricPacket {
    private static final int PROTOCOL = 1;
    public static final PacketType<ServerMessageCsgoPing> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_ping"), ServerMessageCsgoPing::new);

    /** @param side 0 for the terrorists, 1 for the counter-terrorists; {@code color} is the number of the player's colour there */
    public record Ping(int side, boolean enemy, int color, UUID player, double x, double y, double z, String name) {}

    private final Ping ping;

    public ServerMessageCsgoPing(FriendlyByteBuf buf) {
        // A newer version is not guessed at.
        ping = buf.readUnsignedByte() == PROTOCOL ? read(buf) : null;
        buf.skipBytes(buf.readableBytes());
    }

    private static Ping read(FriendlyByteBuf buf) {
        int flags = buf.readUnsignedByte();
        int color = buf.readUnsignedByte();
        UUID player = buf.readUUID();
        double x = buf.readInt() / 16.0;
        double y = buf.readInt() / 16.0;
        double z = buf.readInt() / 16.0;
        byte[] name = new byte[buf.readUnsignedByte()];
        buf.readBytes(name);
        return new Ping(flags & 1, (flags & 2) != 0, color, player, x, y, z, new String(name, StandardCharsets.UTF_8));
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        if (ping == null) {
            buf.writeByte(0);
            return;
        }
        buf.writeByte(PROTOCOL);
        buf.writeByte(ping.side() | (ping.enemy() ? 2 : 0));
        buf.writeByte(ping.color());
        buf.writeUUID(ping.player());
        for (double value : new double[]{ping.x(), ping.y(), ping.z()}) buf.writeInt((int) Math.round(value * 16.0));
        byte[] name = ping.name().getBytes(StandardCharsets.UTF_8);
        buf.writeByte(name.length);
        buf.writeBytes(name);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public Ping ping() { return ping; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        if (ping != null) CsgoPings.apply(ping.player(), ping.name(), ping.color(), ping.enemy(), ping.x(), ping.y(), ping.z());
    }
}
