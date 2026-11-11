package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.BridgeBombClient;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/** Versioned Arena-authoritative C4 visual state. Protocol 3 adds grounded vs airborne plant. */
public final class ServerMessageBombStateV1 implements FabricPacket {
    public static final int PROTOCOL = 3;
    public static final PacketType<ServerMessageBombStateV1> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_bomb_state_v1"),
            ServerMessageBombStateV1::new);

    private final UUID roomId;
    private final String roundId;
    private final int state;
    private final int site;
    private final double x;
    private final double y;
    private final double z;
    private final int remainingTicks;
    private final long revision;
    private final UUID carrierId;
    private final boolean grounded;

    public ServerMessageBombStateV1(FriendlyByteBuf buf) {
        int protocol = buf.readVarInt();
        if (protocol < 1 || protocol > PROTOCOL) {
            throw new IllegalArgumentException("unsupported bomb protocol " + protocol);
        }
        roomId = buf.readUUID();
        roundId = buf.readUtf(256);
        state = buf.readVarInt();
        site = buf.readVarInt();
        x = buf.readDouble();
        y = buf.readDouble();
        z = buf.readDouble();
        remainingTicks = buf.readVarInt();
        revision = buf.readLong();
        UUID parsedCarrier = null;
        if (protocol >= 2 && buf.isReadable()) {
            if (buf.readBoolean() && buf.readableBytes() >= 16) {
                parsedCarrier = buf.readUUID();
            }
        }
        carrierId = parsedCarrier;
        boolean parsedGrounded = true;
        if (protocol >= 3 && buf.isReadable()) {
            parsedGrounded = buf.readBoolean();
        }
        grounded = parsedGrounded;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(PROTOCOL);
        buf.writeUUID(roomId);
        buf.writeUtf(roundId, 256);
        buf.writeVarInt(state);
        buf.writeVarInt(site);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeVarInt(remainingTicks);
        buf.writeLong(revision);
        buf.writeBoolean(carrierId != null);
        if (carrierId != null) buf.writeUUID(carrierId);
        buf.writeBoolean(grounded);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        BridgeBombClient.update(roomId, roundId, state, site, x, y, z, remainingTicks, revision, carrierId, grounded);
    }
}
