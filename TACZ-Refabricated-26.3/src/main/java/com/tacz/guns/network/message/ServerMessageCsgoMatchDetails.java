package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** The money after a loss and the times of the running match, sent when they change. */
public final class ServerMessageCsgoMatchDetails implements FabricPacket {
    private static final int PROTOCOL = 2;
    public static final PacketType<ServerMessageCsgoMatchDetails> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_match_details"), ServerMessageCsgoMatchDetails::new);

    private final int lossMoney;
    private final int maxMoney;
    private final int buySeconds;
    private final int roundSeconds;
    private final int marks;

    public ServerMessageCsgoMatchDetails(FriendlyByteBuf buf) {
        boolean known = buf.readVarInt() == PROTOCOL;
        this.lossMoney = known ? buf.readVarInt() : 0;
        this.maxMoney = known ? buf.readVarInt() : 0;
        this.buySeconds = known ? buf.readVarInt() : 0;
        this.roundSeconds = known ? buf.readVarInt() : 0;
        this.marks = known && buf.isReadable() ? buf.readVarInt() : 0;
        buf.skipBytes(buf.readableBytes());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        for (int value : new int[]{PROTOCOL, lossMoney, maxMoney, buySeconds, roundSeconds, marks}) buf.writeVarInt(value);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        CsgoMatchDetails.apply(lossMoney, maxMoney, buySeconds, roundSeconds);
        CsgoMatchDetails.applyMarks((marks & 1) != 0);
    }
}
