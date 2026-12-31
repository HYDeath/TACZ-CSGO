package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoRoomState;
import com.tacz.guns.csgo.client.CsgoRoomState.Member;
import com.tacz.guns.csgo.client.CsgoRoomState.Room;
import com.tacz.guns.csgo.client.CsgoRoomState.Rule;
import com.tacz.guns.csgo.client.CsgoRoomState.Unit;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A room with its members and rules, for the lobby and the rules screen. */
public final class ServerMessageCsgoRoom implements FabricPacket {
    private static final int PROTOCOL = 1;
    private static final int MAX_MEMBERS = 64;
    private static final int MAX_RULES = 64;
    private static final int MAX_CHOICES = 16;
    public static final PacketType<ServerMessageCsgoRoom> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_room"), ServerMessageCsgoRoom::new);

    private final boolean open;
    private final Room room;

    public ServerMessageCsgoRoom(FriendlyByteBuf buf) {
        if (buf.readVarInt() != PROTOCOL) {
            open = false;
            room = null;
            buf.skipBytes(buf.readableBytes());
            return;
        }
        open = buf.readBoolean();
        String scope = buf.readUtf(256);
        String title = buf.readUtf(256);
        String mode = buf.readUtf(256);
        String note = buf.readUtf(256);
        int flags = buf.readByte();
        List<Member> members = new ArrayList<>();
        for (int left = Math.min(MAX_MEMBERS, buf.readVarInt()); left > 0; left--) {
            UUID id = new UUID(buf.readLong(), buf.readLong());
            String name = buf.readUtf(256);
            int state = buf.readByte();
            members.add(new Member(id, name, state & 3, (state & 4) != 0, (state & 8) != 0, (state & 16) != 0, (state & 32) != 0));
        }
        List<Rule> rules = new ArrayList<>();
        for (int left = Math.min(MAX_RULES, buf.readVarInt()); left > 0; left--) {
            String key = buf.readUtf(256);
            String label = buf.readUtf(256);
            String group = buf.readUtf(256);
            String hint = buf.readUtf(256);
            Unit unit = Unit.values()[Math.clamp(buf.readByte(), 0, Unit.values().length - 1)];
            List<String> choices = new ArrayList<>();
            for (int more = Math.min(MAX_CHOICES, buf.readVarInt()); more > 0; more--) choices.add(buf.readUtf(256));
            String lowest = buf.readUtf(256);
            rules.add(new Rule(key, label, group, hint, unit, List.copyOf(choices), lowest, buf.readVarInt(), buf.readVarInt(),
                    Math.max(1, buf.readVarInt()), buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
        }
        room = new Room(scope, title, mode, note, (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, List.copyOf(members), List.copyOf(rules));
        buf.skipBytes(buf.readableBytes());
    }

    /** Only ever received. */
    @Override
    public void write(FriendlyByteBuf buf) {
        throw new UnsupportedOperationException();
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        if (room == null) return;
        // Without a scope: this player is in no room any more.
        CsgoRoomState.set(room.scope().isEmpty() ? null : room);
        if (open) com.tacz.guns.csgo.client.CsgoRulesScreen.open();
    }
}
