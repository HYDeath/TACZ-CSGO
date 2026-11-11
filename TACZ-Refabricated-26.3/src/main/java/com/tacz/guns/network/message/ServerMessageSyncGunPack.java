package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.resource.ClientIndexManager;
import com.tacz.guns.client.resource.LrTacticalCreativeRefresh;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.CommonNetworkCache;
import com.tacz.guns.resource.network.DataType;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

import java.util.Map;

public class ServerMessageSyncGunPack implements FabricPacket {
    public static final PacketType<ServerMessageSyncGunPack> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_sync_gunpack"), ServerMessageSyncGunPack::new);

    private final Map<DataType, Map<Identifier, String>> cache;

    public ServerMessageSyncGunPack(FriendlyByteBuf buf) {
        this(com.tacz.guns.network.ByteBufMaps.readMap(buf, b -> b.readEnum(DataType.class),
                b -> com.tacz.guns.network.ByteBufMaps.readMap(b, FriendlyByteBuf::readIdentifier, FriendlyByteBuf::readUtf)));
    }

    public ServerMessageSyncGunPack(Map<DataType, Map<Identifier, String>> cache) {
        this.cache = cache;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        com.tacz.guns.network.ByteBufMaps.writeMap(buf, getCache(), FriendlyByteBuf::writeEnum, (buf1, map) ->
                com.tacz.guns.network.ByteBufMaps.writeMap(buf1, map, FriendlyByteBuf::writeIdentifier, FriendlyByteBuf::writeUtf));
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        boolean remoteConnection = player.connection.getConnection() != null && !player.connection.getConnection().isMemoryConnection();
        doSync(this, remoteConnection);
    }


    public Map<DataType, Map<Identifier, String>> getCache() {
        return cache;
    }

    @Environment(EnvType.CLIENT)
    private static void doSync(ServerMessageSyncGunPack message, boolean remoteConnection) {
        if (remoteConnection) {
            CommonAssetsManager.clearInstance();
        }
        CommonNetworkCache.INSTANCE.fromNetwork(message.cache);
        // 通知客户端重新构建ClientIndex
        ClientIndexManager.reload();
        LrTacticalCreativeRefresh.request();
    }
}
