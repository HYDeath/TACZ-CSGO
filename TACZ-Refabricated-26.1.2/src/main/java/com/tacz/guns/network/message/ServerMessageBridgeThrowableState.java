package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.BridgeThrowableClient;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

public final class ServerMessageBridgeThrowableState implements FabricPacket {
    public static final PacketType<ServerMessageBridgeThrowableState> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_bridge_throwable_state"),
            ServerMessageBridgeThrowableState::new);
    private final int entityId;
    private final Identifier throwableId;
    private final double x, y, z, vx, vy, vz;
    private final boolean alive;

    public ServerMessageBridgeThrowableState(FriendlyByteBuf buf) {
        entityId = buf.readVarInt();
        throwableId = buf.readIdentifier();
        x = buf.readDouble(); y = buf.readDouble(); z = buf.readDouble();
        vx = buf.readDouble(); vy = buf.readDouble(); vz = buf.readDouble();
        alive = buf.readBoolean();
    }

    public ServerMessageBridgeThrowableState(int entityId, Identifier throwableId,
                                             double x, double y, double z,
                                             double vx, double vy, double vz, boolean alive) {
        this.entityId = entityId; this.throwableId = throwableId;
        this.x = x; this.y = y; this.z = z;
        this.vx = vx; this.vy = vy; this.vz = vz; this.alive = alive;
    }

    @Override public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId); buf.writeIdentifier(throwableId);
        buf.writeDouble(x); buf.writeDouble(y); buf.writeDouble(z);
        buf.writeDouble(vx); buf.writeDouble(vy); buf.writeDouble(vz);
        buf.writeBoolean(alive);
    }

    @Override public PacketType<?> getType() { return TYPE; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        BridgeThrowableClient.update(entityId, throwableId, x, y, z, vx, vy, vz, alive);
    }
}
