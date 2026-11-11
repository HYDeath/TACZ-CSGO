package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.util.ClientIndexReloadScheduler;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/**
 * 单人（内存连接）不发送整包枪械数据。客户端稍后自己重建索引。
 * 不改变 {@code s2c_sync_gunpack} 的线格式。
 */
public class ServerMessageClientIndexReady implements FabricPacket {
    public static final PacketType<ServerMessageClientIndexReady> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_client_index_ready"),
            buf -> new ServerMessageClientIndexReady());

    public ServerMessageClientIndexReady() {
    }

    @Override
    public void write(FriendlyByteBuf buf) {
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        ClientIndexReloadScheduler.request();
    }
}
