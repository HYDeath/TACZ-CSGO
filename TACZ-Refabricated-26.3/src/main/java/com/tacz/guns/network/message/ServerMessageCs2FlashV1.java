package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.bridge.Cs2FlashDeafen;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/**
 * Bridge-authoritative CS2 hold+fade white overlay plus LR tinnitus.
 * Hold max must stay above Bridge {@code Cs2Flashbang.HOLD_MAX_SECONDS} (3.5)
 * or a face-close pop is discarded as an invalid packet.
 */
public final class ServerMessageCs2FlashV1 implements FabricPacket {
    public static final int PROTOCOL = 3;
    /** Must exceed Bridge hold 3.5; 3.1 used to drop face-close flashes. */
    public static final float HOLD_ACCEPT_SECONDS = 3.65f;
    public static final float DEAFEN_ACCEPT_SECONDS = 6.0f;
    public static final PacketType<ServerMessageCs2FlashV1> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_cs2_flash_v1"),
            ServerMessageCs2FlashV1::new);

    private final float holdSeconds;
    private final float fadeSeconds;
    private final float maxAlpha;
    private final float deafenSeconds;

    public ServerMessageCs2FlashV1(FriendlyByteBuf buf) {
        int version = buf.readUnsignedByte();
        float hold = buf.readFloat();
        float fade = buf.readFloat();
        float alpha = buf.readFloat();
        float deafen = buf.isReadable(4) ? buf.readFloat() : 0.0f;
        if (version != PROTOCOL || !Float.isFinite(hold) || !Float.isFinite(fade) || !Float.isFinite(alpha)
                || !Float.isFinite(deafen)
                || hold < 0.0f || fade < 0.0f || alpha < 0.0f || alpha > 1.01f
                || deafen < 0.0f || deafen > DEAFEN_ACCEPT_SECONDS
                || hold > HOLD_ACCEPT_SECONDS || fade > 2.1f
                || (alpha < 1.0f / 255.0f && deafen < 0.05f)
                || (hold <= 0.0f && fade < 0.05f && deafen < 0.05f)) {
            this.holdSeconds = 0.0f;
            this.fadeSeconds = 0.0f;
            this.maxAlpha = 0.0f;
            this.deafenSeconds = 0.0f;
            if (buf.isReadable()) buf.skipBytes(buf.readableBytes());
            return;
        }
        this.holdSeconds = hold;
        this.fadeSeconds = fade;
        this.maxAlpha = Math.min(1.0f, alpha);
        this.deafenSeconds = deafen;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeByte(PROTOCOL);
        buf.writeFloat(holdSeconds);
        buf.writeFloat(fadeSeconds);
        buf.writeFloat(maxAlpha);
        buf.writeFloat(deafenSeconds);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public float holdSeconds() { return holdSeconds; }

    public float fadeSeconds() { return fadeSeconds; }

    public float maxAlpha() { return maxAlpha; }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender sender) {
        if (maxAlpha > 0.0f && (holdSeconds > 0.0f || fadeSeconds > 0.0f)) {
            Cs2FlashOverlay.apply(holdSeconds, fadeSeconds, maxAlpha);
        }
        if (deafenSeconds >= 0.05f) {
            Cs2FlashDeafen.apply(deafenSeconds);
        }
    }
}
