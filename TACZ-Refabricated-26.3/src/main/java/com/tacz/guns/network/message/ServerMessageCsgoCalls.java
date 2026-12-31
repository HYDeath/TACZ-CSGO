package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoCalls;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** The breaks of a match, timeouts and votes, sent when something of it changes. */
public final class ServerMessageCsgoCalls implements FabricPacket {
    private static final int PROTOCOL = 2;
    public static final PacketType<ServerMessageCsgoCalls> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_calls"), ServerMessageCsgoCalls::new);

    /** Null when the server speaks a newer version of this packet. */
    private final CsgoCalls.State state;

    public ServerMessageCsgoCalls(FriendlyByteBuf buf) {
        this.state = buf.readVarInt() == PROTOCOL ? read(buf) : null;
        buf.skipBytes(buf.readableBytes());
    }

    private static CsgoCalls.State read(FriendlyByteBuf buf) {
        int now = buf.readUnsignedByte();
        CsgoCalls.Break[] breaks = CsgoCalls.Break.values();
        int side = buf.readUnsignedByte();
        int seconds = buf.readVarInt();
        int[] timeouts = {buf.readVarInt(), buf.readVarInt()};
        int next = buf.readUnsignedByte();
        int flags = buf.readUnsignedByte();
        int about = buf.readUnsignedByte();
        CsgoCalls.Issue[] issues = CsgoCalls.Issue.values();
        CsgoCalls.Vote vote = about == 0 || about > issues.length ? null : new CsgoCalls.Vote(issues[about - 1], buf.readUtf(256), buf.readUtf(256), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readUnsignedByte());
        return new CsgoCalls.State(now < breaks.length ? breaks[now] : CsgoCalls.Break.NONE, side, seconds, timeouts, next,
                (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, (flags & 8) != 0, vote);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        CsgoCalls.State now = state;
        if (now == null) {
            buf.writeVarInt(0);
            return;
        }
        buf.writeVarInt(PROTOCOL);
        buf.writeByte(now.now().ordinal());
        buf.writeByte(now.side());
        buf.writeVarInt(now.secondsLeft());
        buf.writeVarInt(now.timeouts()[0]);
        buf.writeVarInt(now.timeouts()[1]);
        buf.writeByte(now.next());
        buf.writeByte((now.mayCall() ? 1 : 0) | (now.maySurrender() ? 2 : 0) | (now.mayBegin() ? 4 : 0) | (now.mayKick() ? 8 : 0));
        CsgoCalls.Vote vote = now.vote();
        buf.writeByte(vote == null ? 0 : vote.issue().ordinal() + 1);
        if (vote == null) return;
        buf.writeUtf(vote.caller(), 256);
        buf.writeUtf(vote.target(), 256);
        buf.writeVarInt(vote.yes());
        buf.writeVarInt(vote.needed());
        buf.writeVarInt(vote.secondsLeft());
        buf.writeByte(vote.own());
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public CsgoCalls.State state() { return state; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        CsgoCalls.apply(state);
    }
}
