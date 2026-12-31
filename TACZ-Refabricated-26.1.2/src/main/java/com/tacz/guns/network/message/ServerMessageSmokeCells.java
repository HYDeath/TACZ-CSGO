package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/** The room a smoke fills, a blast that drives it apart, and its end. */
public final class ServerMessageSmokeCells implements FabricPacket {
    private static final int PROTOCOL = 1;
    private static final int WHOLE = 0;
    private static final int APART = 1;
    private static final int GONE = 2;
    /** What the server makes at most. */
    private static final int MOST = 4096;
    public static final PacketType<ServerMessageSmokeCells> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_smoke_cells"), ServerMessageSmokeCells::new);

    private final byte[] content;

    public ServerMessageSmokeCells(FriendlyByteBuf buf) {
        content = new byte[buf.readableBytes()];
        buf.readBytes(content);
    }

    @Override
    public void write(FriendlyByteBuf buf) { buf.writeBytes(content); }

    @Override
    public PacketType<?> getType() { return TYPE; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        FriendlyByteBuf in = new FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(content));
        if (in.readUnsignedByte() != PROTOCOL) return;
        int kind = in.readUnsignedByte();
        UUID id = in.readUUID();
        switch (kind) {
            case WHOLE -> {
                int side = in.readUnsignedByte();
                int age = in.readInt();
                int duration = in.readInt();
                double[] from = place(in);
                int apart = in.readInt();
                int back = in.readInt();
                double[] blast = place(in);
                int[] low = {in.readInt(), in.readInt(), in.readInt()};
                int count = in.readUnsignedShort();
                if (count == 0 || count > MOST || in.readableBytes() < 3 * count) return;
                int[] cells = new int[3 * count];
                for (int i = 0; i < cells.length; i++) cells[i] = low[i % 3] + in.readUnsignedByte();
                SmokeVisualStore.cells(id, side, age, duration, from[0], from[1], from[2], cells, apart, back, blast);
            }
            case APART -> SmokeVisualStore.apart(id, in.readInt(), in.readInt(), in.readInt(), place(in));
            case GONE -> SmokeVisualStore.gone(id);
            default -> { }
        }
    }

    private static double[] place(FriendlyByteBuf in) { return new double[]{in.readDouble(), in.readDouble(), in.readDouble()}; }
}
