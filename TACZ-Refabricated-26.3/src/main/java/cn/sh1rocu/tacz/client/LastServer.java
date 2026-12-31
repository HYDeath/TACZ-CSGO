package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.compat.YsmActionBridge;
import com.tacz.guns.client.bridge.BridgeAuthorityClient;
import com.tacz.guns.client.bridge.BridgeBallisticTrailClient;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.bridge.BridgeCorpseClient;
import com.tacz.guns.client.bridge.BridgeThrowableClient;
import com.tacz.guns.client.bridge.Cs2FlashDeafen;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoToastOverlay;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** What the server told is forgotten together with it, on the thread that draws it. */
final class LastServer {
    /** A connection that broke; seen on the network thread. */
    private static volatile ClientPacketListener broken;

    private LastServer() {}

    static void register() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            // Not as a task: the game throws those away when it closes the world.
            if (client.isSameThread()) forget("disconnect");
            else broken = handler;
        });
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            ClientPacketListener last = broken;
            if (last == null) return;
            broken = null;
            // The next server may be there already; JOIN has forgotten the last one then.
            if (client.getConnection() == null || client.getConnection() == last) forget("disconnect");
        });
        // A proxy changes the server without a DISCONNECT.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> forget("join"));
    }

    private static void forget(String reason) {
        BridgeAuthorityClient.clear();
        com.tacz.guns.client.bridge.GunNumbersClient.clear();
        com.tacz.guns.csgo.client.MatchShotGap.clear();
        BridgeBallisticTrailClient.clear(reason);
        BridgeBombClient.clear();
        BridgeCorpseClient.clear();
        BridgeThrowableClient.clear();
        SmokeVisualStore.clear();
        com.tacz.guns.client.bridge.FireVisualStore.clear();
        YsmActionBridge.clearAll();
        Cs2FlashOverlay.forget();
        Cs2FlashDeafen.clear();
        CsgoBuyClientState.clear();
        com.tacz.guns.csgo.client.CsgoRadarMap.clear();
        CsgoMatchEndScreen.clear();
        CsgoToastOverlay.clear();
    }
}
