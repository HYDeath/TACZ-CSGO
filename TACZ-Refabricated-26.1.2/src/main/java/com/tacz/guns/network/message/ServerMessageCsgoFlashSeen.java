package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/** S2C to somebody who watches a match: this player has been blinded. */
public final class ServerMessageCsgoFlashSeen implements FabricPacket {
    public static final PacketType<ServerMessageCsgoFlashSeen> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_csgo_flash_seen"), ServerMessageCsgoFlashSeen::new);

    private final UUID player;
    private final ServerMessageCs2FlashV1 flash;

    public ServerMessageCsgoFlashSeen(FriendlyByteBuf buf) {
        player = buf.readUUID();
        flash = new ServerMessageCs2FlashV1(buf);
        buf.skipBytes(buf.readableBytes());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeUUID(player);
        flash.write(buf);
    }

    @Override
    public PacketType<?> getType() { return TYPE; }

    public UUID player() { return player; }

    public ServerMessageCs2FlashV1 flash() { return flash; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer self, PacketSender sender) { Cs2FlashOverlay.seen(player, flash.holdSeconds(), flash.fadeSeconds(), flash.maxAlpha()); }
}
