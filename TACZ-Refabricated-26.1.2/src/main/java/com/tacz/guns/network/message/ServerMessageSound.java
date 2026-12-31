package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.client.sound.SoundPlayManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public class ServerMessageSound implements FabricPacket {
    public static final PacketType<ServerMessageSound> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_sound"), ServerMessageSound::new);

    /** The place is told in parts of a block. */
    private static final double UNITS = 16.0;

    private final int entityId;
    private final Identifier gunId;
    private final Identifier gunDisplayId;
    private final String soundName;
    private final float volume;
    private final float pitch;
    private final int distance;
    /** Where it was made, or null when only the entity tells. */
    @Nullable
    private final Vec3 place;

    public ServerMessageSound(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readIdentifier(), buf.readIdentifier(), buf.readUtf(), buf.readFloat(), buf.readFloat(), buf.readInt(),
                buf.isReadable() ? new Vec3(buf.readInt() / UNITS, buf.readInt() / UNITS, buf.readInt() / UNITS) : null);
    }

    public ServerMessageSound(int entityId, Identifier gunId, Identifier gunDisplayId, String soundName, float volume, float pitch, int distance) {
        this(entityId, gunId, gunDisplayId, soundName, volume, pitch, distance, null);
    }

    private ServerMessageSound(int entityId, Identifier gunId, Identifier gunDisplayId, String soundName, float volume, float pitch, int distance, @Nullable Vec3 place) {
        this.entityId = entityId;
        this.gunId = gunId;
        this.gunDisplayId = gunDisplayId;
        this.soundName = soundName;
        this.volume = volume;
        this.pitch = pitch;
        this.distance = distance;
        this.place = place;
    }

    public ServerMessageSound(int entityId, Identifier gunId, String soundName, float volume, float pitch, int distance) {
        this(entityId, gunId, DefaultAssets.DEFAULT_GUN_DISPLAY_ID, soundName, volume, pitch, distance);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeIdentifier(gunId);
        buf.writeIdentifier(gunDisplayId);
        buf.writeUtf(soundName);
        buf.writeFloat(volume);
        buf.writeFloat(pitch);
        buf.writeInt(distance);
        if (place == null) return;
        for (double value : new double[]{place.x, place.y, place.z}) buf.writeInt((int) Math.round(value * UNITS));
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        SoundPlayManager.playMessageSound(this);
    }

    public int getEntityId() {
        return entityId;
    }

    public Identifier getGunId() {
        return gunId;
    }

    public Identifier getGunDisplayId() {
        return gunDisplayId;
    }

    public String getSoundName() {
        return soundName;
    }

    public float getVolume() {
        return volume;
    }

    public float getPitch() {
        return pitch;
    }

    public int getDistance() {
        return distance;
    }

    /** Whoever made it may be too far away or behind a smoke; then the client has no such entity. */
    @Nullable
    public Vec3 getPlace() {
        return place;
    }
}
