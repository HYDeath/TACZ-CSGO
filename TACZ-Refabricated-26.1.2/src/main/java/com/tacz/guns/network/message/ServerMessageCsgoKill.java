package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoKillFeed;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/** One line of the kill feed. A server only sends it to clients that listen on this channel. */
public final class ServerMessageCsgoKill implements FabricPacket {
    private static final int PROTOCOL = 1;
    public static final PacketType<ServerMessageCsgoKill> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_kill"), ServerMessageCsgoKill::new);

    /** @param side 0 for T, 1 for CT, 2 for anybody else */
    public record Person(int side, UUID id, String name) {}

    private final int flags;
    private final String weaponId;
    private final String weaponName;
    /** Null when the server speaks a newer version of this packet. */
    private final Person victim;
    private final Person killer;
    private final Person assister;

    public ServerMessageCsgoKill(FriendlyByteBuf buf) {
        boolean known = buf.readVarInt() == PROTOCOL;
        this.flags = known ? buf.readVarInt() : 0;
        this.weaponId = known ? buf.readUtf(256) : "";
        this.weaponName = known ? buf.readUtf(256) : "";
        this.victim = known ? readPerson(buf) : null;
        this.killer = known ? readPerson(buf) : null;
        this.assister = known ? readPerson(buf) : null;
        buf.skipBytes(buf.readableBytes());
    }

    static Person readPerson(FriendlyByteBuf buf) {
        int side = buf.readUnsignedByte();
        return side > 2 ? null : new Person(side, new UUID(buf.readLong(), buf.readLong()), buf.readUtf(256));
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(PROTOCOL);
        buf.writeVarInt(flags);
        buf.writeUtf(weaponId, 256);
        buf.writeUtf(weaponName, 256);
        writePerson(buf, victim);
        writePerson(buf, killer);
        writePerson(buf, assister);
    }

    static void writePerson(FriendlyByteBuf buf, Person person) {
        buf.writeByte(person == null ? 3 : person.side());
        if (person == null) return;
        buf.writeLong(person.id().getMostSignificantBits());
        buf.writeLong(person.id().getLeastSignificantBits());
        buf.writeUtf(person.name(), 256);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        if (victim != null) CsgoKillFeed.add(victim, killer, assister, weaponId, weaponName, flags);
    }
}
