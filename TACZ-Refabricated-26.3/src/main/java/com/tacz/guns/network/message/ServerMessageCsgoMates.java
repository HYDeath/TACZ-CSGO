package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoMates;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Health, armor, guns and money of the own side; the server never tells anything about the other one. */
public final class ServerMessageCsgoMates implements FabricPacket {
    private static final int PROTOCOL = 1;
    public static final PacketType<ServerMessageCsgoMates> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_mates"), ServerMessageCsgoMates::new);

    private final List<CsgoMates.Mate> mates;

    public ServerMessageCsgoMates(FriendlyByteBuf buf) {
        List<CsgoMates.Mate> all = new ArrayList<>();
        // A newer version is not guessed at.
        if (buf.readUnsignedByte() == PROTOCOL) {
            int count = buf.readUnsignedByte();
            for (int i = 0; i < count; i++) {
                var id = buf.readUUID();
                int health = buf.readShort();
                int most = buf.readShort();
                int armor = buf.readUnsignedByte();
                int flags = buf.readUnsignedByte();
                int money = buf.readInt();
                int things = buf.readUnsignedByte();
                List<CsgoMates.Thing> ids = new ArrayList<>();
                for (int k = 0; k < things; k++) ids.add(new CsgoMates.Thing(text(buf), buf.readShort()));
                all.add(new CsgoMates.Mate(id, health, most, armor, (flags & 1) != 0, (flags & 2) != 0, money, List.copyOf(ids), text(buf)));
            }
        }
        buf.skipBytes(buf.readableBytes());
        mates = List.copyOf(all);
    }

    private static String text(FriendlyByteBuf buf) {
        return buf.readCharSequence(buf.readUnsignedShort(), StandardCharsets.UTF_8).toString();
    }

    private static void text(FriendlyByteBuf buf, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        buf.writeShort(bytes.length);
        buf.writeBytes(bytes);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeByte(PROTOCOL);
        buf.writeByte(mates.size());
        for (CsgoMates.Mate mate : mates) {
            buf.writeUUID(mate.id());
            buf.writeShort(mate.health());
            buf.writeShort(mate.most());
            buf.writeByte(mate.armor());
            buf.writeByte((mate.helmet() ? 1 : 0) | (mate.kit() ? 2 : 0));
            buf.writeInt(mate.money());
            buf.writeByte(mate.things().size());
            for (CsgoMates.Thing thing : mate.things()) {
                text(buf, thing.id());
                buf.writeShort(thing.reserve());
            }
            text(buf, mate.wish());
        }
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public List<CsgoMates.Mate> mates() { return mates; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        CsgoMates.apply(mates);
    }
}
