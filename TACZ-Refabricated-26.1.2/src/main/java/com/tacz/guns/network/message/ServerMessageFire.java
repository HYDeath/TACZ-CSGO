package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.FireVisualStore;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/** The flames of a molotov or an incendiary grenade: a new fire, more flames, some that a smoke has put out, and the end. */
public final class ServerMessageFire implements FabricPacket {
    private static final int PROTOCOL = 1;
    private static final int START = 0;
    private static final int FLAMES = 1;
    private static final int GONE = 2;
    private static final int END = 3;
    public static final PacketType<ServerMessageFire> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_fire"), ServerMessageFire::new);

    private final int protocol;
    private int kind;
    private UUID id;
    private float seconds;
    private boolean incendiary;
    private int[] numbers = {};
    private float[] places = {};

    public ServerMessageFire(FriendlyByteBuf buf) {
        protocol = buf.readUnsignedByte();
        if (protocol != PROTOCOL) {
            buf.skipBytes(buf.readableBytes());
            return;
        }
        kind = buf.readUnsignedByte();
        id = buf.readUUID();
        if (kind == START) {
            seconds = buf.readFloat();
            incendiary = buf.readBoolean();
        }
        if (kind == END) return;
        numbers = new int[buf.readUnsignedByte()];
        places = new float[kind == GONE ? 0 : 3 * numbers.length];
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = buf.readUnsignedByte();
            if (kind != GONE) for (int k = 0; k < 3; k++) places[3 * i + k] = buf.readFloat();
        }
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeByte(protocol);
        if (protocol != PROTOCOL) return;
        buf.writeByte(kind);
        buf.writeUUID(id);
        if (kind == START) {
            buf.writeFloat(seconds);
            buf.writeBoolean(incendiary);
        }
        if (kind == END) return;
        buf.writeByte(numbers.length);
        for (int i = 0; i < numbers.length; i++) {
            buf.writeByte(numbers[i]);
            if (kind != GONE) for (int k = 0; k < 3; k++) buf.writeFloat(places[3 * i + k]);
        }
    }

    @Override
    public PacketType<?> getType() { return TYPE; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        if (protocol != PROTOCOL) return;
        switch (kind) {
            case START, FLAMES -> {
                if (kind == START) FireVisualStore.start(id, player.level().dimension(), Math.clamp(seconds, 0.0f, 60.0f), incendiary);
                for (int i = 0; i < numbers.length; i++) FireVisualStore.flame(id, numbers[i], places[3 * i], places[3 * i + 1], places[3 * i + 2]);
            }
            case GONE -> { for (int number : numbers) FireVisualStore.gone(id, number); }
            case END -> FireVisualStore.end(id);
            default -> { }
        }
    }
}
