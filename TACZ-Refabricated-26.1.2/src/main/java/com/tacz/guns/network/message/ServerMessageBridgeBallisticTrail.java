package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.BridgeBallisticTrailClient;
import com.tacz.guns.client.util.TaczClientDiagnostics;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

public final class ServerMessageBridgeBallisticTrail implements FabricPacket {
    public static final PacketType<ServerMessageBridgeBallisticTrail> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_bridge_ballistic_trail"),
            ServerMessageBridgeBallisticTrail::new);
    public static final int VERSION = 6;
    private final int protocolVersion;
    private final double startX, startY, startZ, endX, endY, endZ;
    private final float speed;
    private final int duration;
    private final String gunId;
    private final String gunDisplayId;
    private final String ammoId;
    private final double velocityX, velocityY, velocityZ;
    private final int shooterEntityId;
    private final boolean rocket;
    private final float gravity;
    private final float friction;

    public ServerMessageBridgeBallisticTrail(FriendlyByteBuf buf) {
        protocolVersion = buf.readUnsignedByte();
        if (protocolVersion != 5 && protocolVersion != VERSION) {
            throw new IllegalArgumentException("Unsupported ballistic trail version " + protocolVersion);
        }
        startX = buf.readDouble(); startY = buf.readDouble(); startZ = buf.readDouble();
        endX = buf.readDouble(); endY = buf.readDouble(); endZ = buf.readDouble();
        speed = buf.readFloat(); duration = buf.readUnsignedShort();
        gunId = buf.readUtf(128);
        gunDisplayId = buf.readUtf(128);
        ammoId = buf.readUtf(128);
        velocityX = buf.readDouble(); velocityY = buf.readDouble(); velocityZ = buf.readDouble();
        shooterEntityId = buf.readInt();
        rocket = buf.readBoolean();
        gravity = buf.readFloat();
        friction = buf.readFloat();
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeByte(VERSION);
        buf.writeDouble(startX); buf.writeDouble(startY); buf.writeDouble(startZ);
        buf.writeDouble(endX); buf.writeDouble(endY); buf.writeDouble(endZ);
        buf.writeFloat(speed); buf.writeShort(duration);
        buf.writeUtf(gunId, 128); buf.writeUtf(gunDisplayId, 128); buf.writeUtf(ammoId, 128);
        buf.writeDouble(velocityX); buf.writeDouble(velocityY); buf.writeDouble(velocityZ);
        buf.writeInt(shooterEntityId);
        buf.writeBoolean(rocket);
        buf.writeFloat(gravity); buf.writeFloat(friction);
    }

    public ServerMessageBridgeBallisticTrail(double startX, double startY, double startZ,
                                             double endX, double endY, double endZ,
                                             float speed, int duration, String gunId, String gunDisplayId,
                                             String ammoId, double velocityX, double velocityY, double velocityZ,
                                             float gravity, float friction, int shooterEntityId, boolean rocket) {
        this.protocolVersion = VERSION;
        this.startX = startX; this.startY = startY; this.startZ = startZ;
        this.endX = endX; this.endY = endY; this.endZ = endZ;
        this.speed = speed; this.duration = duration;
        this.gunId = gunId; this.gunDisplayId = gunDisplayId; this.ammoId = ammoId;
        this.velocityX = velocityX; this.velocityY = velocityY; this.velocityZ = velocityZ;
        this.shooterEntityId = shooterEntityId; this.rocket = rocket;
        this.gravity = gravity; this.friction = friction;
    }

    @Override public PacketType<?> getType() { return TYPE; }

    private static String formatVec(double x, double y, double z) {
        return String.format(java.util.Locale.ROOT, "(%.3f,%.3f,%.3f)", x, y, z);
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        TaczClientDiagnostics.infoEvery("bridge-trail", "received", 2000,
                "received v{} rocket={} duration={} gun={} ammo={} S={} E={} v0={}",
                protocolVersion, rocket, duration, gunId, ammoId,
                formatVec(startX, startY, startZ), formatVec(endX, endY, endZ),
                formatVec(velocityX, velocityY, velocityZ));
        Minecraft.getInstance().execute(() -> {
            if (Minecraft.getInstance().level == null || player.isRemoved()) return;
            Entity owner = Minecraft.getInstance().level.getEntity(shooterEntityId);
            BridgeBallisticTrailClient.enqueue(startX, startY, startZ, endX, endY, endZ,
                    duration, gravity, friction, speed, gunId, gunDisplayId, ammoId,
                    new Vec3(velocityX, velocityY, velocityZ), owner, rocket);
        });
    }
}
