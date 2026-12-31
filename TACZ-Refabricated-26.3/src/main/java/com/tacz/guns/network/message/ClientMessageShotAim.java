package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.network.NetworkHandler;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Where the player looks when a shot leaves or a knife is swung, sent right before {@link ClientMessagePlayerShoot},
 * {@link ClientMessagePlayerMelee} and the swing of an LR knife. The game itself tells the server only once per tick,
 * so a bullet fired while turning flew past the crosshair.
 */
public final class ClientMessageShotAim implements FabricPacket {
    public static final PacketType<ClientMessageShotAim> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_shot_aim"),
            ClientMessageShotAim::new);

    private final float yaw;
    private final float pitch;

    public ClientMessageShotAim(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    /** The view as it is now, for the shot or swing that goes out next; only to servers that listen for it. */
    @Environment(EnvType.CLIENT)
    public static void send(Player player) {
        if (ClientPlayNetworking.canSend(TYPE.payloadType())) {
            NetworkHandler.sendToServer(new ClientMessageShotAim(player.getYRot(), player.getXRot()));
        }
    }

    public ClientMessageShotAim(FriendlyByteBuf buf) {
        this(buf.readFloat(), buf.readFloat());
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeFloat(yaw);
        buf.writeFloat(pitch);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
