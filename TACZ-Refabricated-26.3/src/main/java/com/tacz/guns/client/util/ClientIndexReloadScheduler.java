package com.tacz.guns.client.util;

import com.tacz.guns.client.resource.ClientIndexManager;
import com.tacz.guns.client.resource.LrTacticalCreativeRefresh;
import com.tacz.guns.util.TaczPerf;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

/**
 * 单人进图时把客户端索引重建推迟到世界加载之后的客户端 tick，避免堵住“正在加载世界”。
 */
@Environment(EnvType.CLIENT)
public final class ClientIndexReloadScheduler {
    private static volatile boolean pending;

    private ClientIndexReloadScheduler() {
    }

    public static void request() {
        pending = true;
    }

    public static void tick() {
        if (!pending) {
            return;
        }
        pending = false;
        long started = TaczPerf.start();
        ClientIndexManager.reload();
        LrTacticalCreativeRefresh.request();
        TaczPerf.end("client-index-reload", started);
    }
}
