package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.entity.IGunOperator;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

public class ClientMessagePlayerFireSelect implements FabricPacket {
    public static final PacketType<ClientMessagePlayerFireSelect> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_player_fire_select"), ClientMessagePlayerFireSelect::new);

    // 客户端刚轮换到的开火模式。Bridge(Bukkit)服务端据此写回权威代理 NBT（问题2）；
    // 原生集成服务端 handle() 忽略此值、仍自行轮换，行为不变。
    private final com.tacz.guns.api.item.gun.FireMode fireMode;

    public ClientMessagePlayerFireSelect() {
        this(com.tacz.guns.api.item.gun.FireMode.UNKNOWN);
    }

    public ClientMessagePlayerFireSelect(com.tacz.guns.api.item.gun.FireMode fireMode) {
        this.fireMode = fireMode == null ? com.tacz.guns.api.item.gun.FireMode.UNKNOWN : fireMode;
    }

    public ClientMessagePlayerFireSelect(FriendlyByteBuf buf) {
        this(buf.readEnum(com.tacz.guns.api.item.gun.FireMode.class));
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeEnum(fireMode);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
        IGunOperator.fromLivingEntity(player).fireSelect();
    }
}
