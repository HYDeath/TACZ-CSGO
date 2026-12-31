package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoRadar;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Where the own side is, which enemies it sees or has seen, and the C4 if it knows where that is. */
public final class ServerMessageCsgoRadar implements FabricPacket {
    private static final int PROTOCOL = 1;
    private static final double PLACE = 16.0;
    public static final PacketType<ServerMessageCsgoRadar> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_radar"), ServerMessageCsgoRadar::new);

    /** Null when the server speaks a newer version of this packet. */
    private final CsgoRadar.State state;

    public ServerMessageCsgoRadar(FriendlyByteBuf buf) {
        this.state = buf.readUnsignedByte() == PROTOCOL ? read(buf) : null;
        buf.skipBytes(buf.readableBytes());
    }

    private static CsgoRadar.State read(FriendlyByteBuf buf) {
        int flags = buf.readUnsignedByte();
        int plan = buf.readInt();
        List<CsgoRadar.Friend> friends = new ArrayList<>();
        for (int left = buf.readUnsignedByte(); left > 0; left--) {
            int about = buf.readUnsignedByte();
            int color = buf.readUnsignedByte();
            UUID id = new UUID(buf.readLong(), buf.readLong());
            CsgoRadar.Place place = place(buf);
            friends.add(new CsgoRadar.Friend(id, about & 1, color, (about & 2) != 0, place, buf.readByte() * 360.0f / 256.0f));
        }
        List<CsgoRadar.Enemy> enemies = new ArrayList<>();
        for (int left = buf.readUnsignedByte(); left > 0; left--) enemies.add(new CsgoRadar.Enemy(buf.readUnsignedByte(), buf.readUnsignedByte(), place(buf)));
        int bomb = buf.readUnsignedByte();
        return new CsgoRadar.State((flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, plan, List.copyOf(friends), List.copyOf(enemies), bomb == 2, bomb == 0 ? null : place(buf));
    }

    private static CsgoRadar.Place place(FriendlyByteBuf buf) {
        return new CsgoRadar.Place(buf.readInt() / PLACE, buf.readInt() / PLACE, buf.readInt() / PLACE);
    }

    private static void place(FriendlyByteBuf buf, CsgoRadar.Place place) {
        buf.writeInt((int) Math.round(place.x() * PLACE));
        buf.writeInt((int) Math.round(place.y() * PLACE));
        buf.writeInt((int) Math.round(place.z() * PLACE));
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        CsgoRadar.State now = state;
        if (now == null) {
            buf.writeByte(0);
            return;
        }
        buf.writeByte(PROTOCOL);
        buf.writeByte((now.radar() ? 1 : 0) | (now.names() ? 2 : 0));
        buf.writeInt(now.plan());
        buf.writeByte(now.friends().size());
        for (CsgoRadar.Friend friend : now.friends()) {
            buf.writeByte(friend.side() | (friend.bomb() ? 2 : 0));
            buf.writeByte(friend.color());
            buf.writeLong(friend.id().getMostSignificantBits());
            buf.writeLong(friend.id().getLeastSignificantBits());
            place(buf, friend.place());
            buf.writeByte(Math.round(friend.yaw() * 256.0f / 360.0f));
        }
        buf.writeByte(now.enemies().size());
        for (CsgoRadar.Enemy enemy : now.enemies()) {
            buf.writeByte(enemy.key());
            buf.writeByte(enemy.age());
            place(buf, enemy.place());
        }
        buf.writeByte(now.bomb() == null ? 0 : now.planted() ? 2 : 1);
        if (now.bomb() != null) place(buf, now.bomb());
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public CsgoRadar.State state() { return state; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        CsgoRadar.apply(state);
    }
}
