package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.api.TimelessAPI;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

public class ClientMessagePlayerBoltGun implements FabricPacket {
    public static final PacketType<ClientMessagePlayerBoltGun> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_player_bolt_gun"), ClientMessagePlayerBoltGun::new);

    public ClientMessagePlayerBoltGun() {

    }

    public ClientMessagePlayerBoltGun(FriendlyByteBuf buf) {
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
        var stack = player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null || gun.hasBulletInBarrel(stack)) {
            return;
        }
        boolean manualAction = TimelessAPI.getCommonGunIndex(gun.getGunId(stack))
                .map(index -> index.getGunData().getBolt() == Bolt.MANUAL_ACTION)
                .orElse(false);
        if (!manualAction || IGunOperator.fromLivingEntity(player).getSynIsBolting()) {
            return;
        }
        IGunOperator.fromLivingEntity(player).bolt();
    }
}
