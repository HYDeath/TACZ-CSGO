package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** C2S walk/silent-step state for arena-authoritative movement and footsteps. */
public final class ClientMessageCsgoWalk implements FabricPacket {
    public static final PacketType<ClientMessageCsgoWalk> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_csgo_walk"),
            ClientMessageCsgoWalk::new);

    private final boolean walking;

    public ClientMessageCsgoWalk(boolean walking) {
        this.walking = walking;
    }

    public ClientMessageCsgoWalk(FriendlyByteBuf buf) {
        this.walking = buf.readBoolean();
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(walking);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
    }
}
