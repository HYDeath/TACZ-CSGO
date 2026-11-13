package com.tacz.guns.client.event;

import com.tacz.guns.client.compat.RecipeViewerReloadBridge;
import com.tacz.guns.client.resource.ClientIndexManager;
import com.tacz.guns.compat.lrtactical.MeleeCompatClient;
import com.tacz.guns.resource.network.CommonNetworkCache;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

@Environment(EnvType.CLIENT)
public class CommonNetworkCacheEvent {
    public static void onClientPlayerLoggingIn(ClientPacketListener handler, Minecraft client) {
        if (handler.getConnection() == null || handler.getConnection().isMemoryConnection()) {
            return;
        }
        // 只清 network cache（上次多人服务器的缓存），保留本地枪包数据。
        // 如果服务端是真实 TACZ Fabric 服务端，它会发 s2c_sync_gunpack，
        // ServerMessageSyncGunPack.doSync() 里会调用 CommonAssetsManager.clearInstance()
        // 然后再用服务端数据覆盖。
        // 如果服务端是 Paper/Folia + TACZServerBridge（无枪包数据），
        // 则本地枪包保持原样，客户端可以正常渲染。
        CommonNetworkCache.INSTANCE.clear();
        MeleeCompatClient.clear();
        com.tacz.guns.client.gameplay.KnifeGunClient.clear();
        ClientIndexManager.clear();
        ClientIndexManager.reload(); // 用本地数据（CommonAssetsManager）重建 ClientIndex
    }
}
