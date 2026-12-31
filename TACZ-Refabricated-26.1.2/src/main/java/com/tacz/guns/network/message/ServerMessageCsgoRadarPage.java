package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoMapRadarScreen;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;

/** How a map looks on the radar, or why it does not, for the page of an admin. */
public final class ServerMessageCsgoRadarPage implements FabricPacket {
    private static final int PROTOCOL = 1;
    public static final PacketType<ServerMessageCsgoRadarPage> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_radar_page"), ServerMessageCsgoRadarPage::new);

    private final byte[] content;

    public ServerMessageCsgoRadarPage(FriendlyByteBuf buf) {
        content = new byte[buf.readableBytes()];
        buf.readBytes(content);
    }

    @Override
    public void write(FriendlyByteBuf buf) { buf.writeBytes(content); }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        FriendlyByteBuf in = new FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(content));
        if (in.readUnsignedByte() != PROTOCOL) return;
        String map = text(in);
        boolean reading = in.readBoolean();
        String problem = text(in);
        int took = in.readInt();
        int seconds = in.readInt();
        CsgoMapRadarScreen.Known known = !in.readBoolean() ? null
                : new CsgoMapRadarScreen.Known(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt());
        byte[] packed = null;
        // The message that a player of a match gets: its protocol, the version, and the plan.
        if (known != null && in.readableBytes() > 5 && in.readUnsignedByte() == PROTOCOL && in.readInt() == known.version()) {
            packed = new byte[in.readableBytes()];
            in.readBytes(packed);
        }
        CsgoMapRadarScreen.receive(new CsgoMapRadarScreen.News(map, reading, problem, took, seconds, known), packed);
    }

    private static String text(FriendlyByteBuf in) {
        byte[] bytes = new byte[in.readUnsignedShort()];
        in.readBytes(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
