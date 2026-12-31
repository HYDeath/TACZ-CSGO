package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoHurtFrom;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** S2C to the victim of a hit in a match: which side it came from, and how much it took. */
public record ServerMessageCsgoHurtFrom(short turn, int damage) implements FabricPacket {
    public static final PacketType<ServerMessageCsgoHurtFrom> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_hurt_from"), ServerMessageCsgoHurtFrom::read);

    private static ServerMessageCsgoHurtFrom read(FriendlyByteBuf buf) {
        ServerMessageCsgoHurtFrom read = new ServerMessageCsgoHurtFrom(buf.readShort(), buf.readUnsignedByte());
        buf.skipBytes(buf.readableBytes());
        return read;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeShort(turn);
        buf.writeByte(damage);
    }

    @Override
    public PacketType<?> getType() { return TYPE; }

    /** In degrees, as the game counts where somebody looks. */
    public float yaw() { return turn * 360.0f / 65_536.0f; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer self, PacketSender sender) { CsgoHurtFrom.hit(yaw(), damage); }
}
