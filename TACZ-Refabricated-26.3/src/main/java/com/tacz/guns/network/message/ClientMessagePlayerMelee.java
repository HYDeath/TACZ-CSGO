package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.entity.IGunOperator;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

public class ClientMessagePlayerMelee implements FabricPacket {
    public static final PacketType<ClientMessagePlayerMelee> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_player_melee"), ClientMessagePlayerMelee::new);

    /** 0 = light (left click), 1 = heavy (right click). Only knife guns tell them apart. */
    private final int action;

    public ClientMessagePlayerMelee(FriendlyByteBuf buf) {
        this(buf.isReadable() ? buf.readVarInt() : 0);
    }

    public ClientMessagePlayerMelee() {
        this(0);
    }

    public ClientMessagePlayerMelee(int action) {
        this.action = action == 1 ? 1 : 0;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(action);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
        IGunOperator.fromLivingEntity(player).melee();
    }
}
