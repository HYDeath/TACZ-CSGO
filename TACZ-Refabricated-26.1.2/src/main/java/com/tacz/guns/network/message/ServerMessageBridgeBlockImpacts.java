package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.particle.BulletHoleParticle;
import io.netty.handler.codec.DecoderException;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Bridge-only confirmation for authoritative per-pellet block impacts. */
public final class ServerMessageBridgeBlockImpacts implements FabricPacket {
    public static final PacketType<ServerMessageBridgeBlockImpacts> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_bridge_block_impacts"),
            ServerMessageBridgeBlockImpacts::new);

    private static final int VERSION = 1;
    private static final int MAX_IMPACTS = 32;
    private static final int MAX_GUN_ID_LENGTH = 128;
    private static final int IMPACT_BYTES = Double.BYTES * 3 + Integer.BYTES * 3 + 1;

    private final int shotSequence;
    private final String gunId;
    private final List<Impact> impacts;

    public ServerMessageBridgeBlockImpacts(FriendlyByteBuf buf) {
        int version = buf.readUnsignedByte();
        if (version != VERSION) {
            throw new DecoderException("Unsupported Bridge block-impact version: " + version);
        }

        this.shotSequence = buf.readInt();
        this.gunId = buf.readUtf(MAX_GUN_ID_LENGTH);
        if (Identifier.tryParse(gunId) == null) {
            throw new DecoderException("Invalid Bridge block-impact gun id");
        }

        int count = buf.readUnsignedByte();
        if (count > MAX_IMPACTS || buf.readableBytes() != count * IMPACT_BYTES) {
            throw new DecoderException("Invalid Bridge block-impact count or payload size");
        }

        List<Impact> decoded = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double x = buf.readDouble();
            double y = buf.readDouble();
            double z = buf.readDouble();
            int blockX = buf.readInt();
            int blockY = buf.readInt();
            int blockZ = buf.readInt();
            int face = buf.readUnsignedByte();
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || face >= Direction.values().length) {
                throw new DecoderException("Invalid Bridge block impact");
            }
            decoded.add(new Impact(x, y, z, new BlockPos(blockX, blockY, blockZ), Direction.values()[face]));
        }
        this.impacts = List.copyOf(decoded);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeByte(VERSION);
        buf.writeInt(shotSequence);
        buf.writeUtf(gunId, MAX_GUN_ID_LENGTH);
        buf.writeByte(impacts.size());
        for (Impact impact : impacts) {
            buf.writeDouble(impact.x);
            buf.writeDouble(impact.y);
            buf.writeDouble(impact.z);
            buf.writeInt(impact.blockPos.getX());
            buf.writeInt(impact.blockPos.getY());
            buf.writeInt(impact.blockPos.getZ());
            buf.writeByte(impact.face.ordinal());
        }
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            ClientLevel level = minecraft.level;
            if (level == null || minecraft.player == null) return;
            IGun gun = IGun.getIGunOrNull(minecraft.player.getMainHandItem());
            String authoritativeGunId = gun == null ? gunId : gun.getGunId(minecraft.player.getMainHandItem()).toString();
            String displayId = gunId;
            String ammoId = gunId;
            if (gun != null) {
                displayId = gun.getGunDisplayId(minecraft.player.getMainHandItem()).toString();
                ammoId = TimelessAPI.getClientGunIndex(gun.getGunId(minecraft.player.getMainHandItem()))
                        .map(index -> index.getGunData().getAmmoId().toString()).orElse(gunId);
            }
            for (Impact impact : impacts) {
                if (!level.hasChunkAt(impact.blockPos)
                        || level.getBlockState(impact.blockPos).isAir()) continue;
                minecraft.particleEngine.add(new BulletHoleParticle(
                        level, impact.x, impact.y, impact.z, impact.face, impact.blockPos,
                        ammoId, authoritativeGunId, displayId));
            }
        });
    }

    private record Impact(double x, double y, double z, BlockPos blockPos, Direction face) {}
}
