package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.entity.IGunOperator;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

public class ClientMessagePlayerReloadGun implements FabricPacket {
    public static final PacketType<ClientMessagePlayerReloadGun> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_player_reload"), ClientMessagePlayerReloadGun::new);

    public ClientMessagePlayerReloadGun() {

    }

    public ClientMessagePlayerReloadGun(FriendlyByteBuf buf) {
        this();
    }

    @Override
    public void write(FriendlyByteBuf buf) {

    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
        IGunOperator.fromLivingEntity(player).reload();
    }
}
