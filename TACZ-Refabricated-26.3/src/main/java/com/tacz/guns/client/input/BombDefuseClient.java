package com.tacz.guns.client.input;

import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.compat.lrtactical.ClientMessageBombCancelDefuse;
import com.tacz.guns.compat.lrtactical.ClientMessageBombDefuse;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Near a planted C4, the inventory key (default E) is hold-to-defuse and
 * must not open the backpack.
 */
@Environment(EnvType.CLIENT)
public final class BombDefuseClient {
    private static boolean holding;

    private BombDefuseClient() {}

    public static boolean isHolding() {
        return holding;
    }

    public static boolean shouldStealInventoryKey(Minecraft client) {
        return client != null && com.tacz.guns.client.compat.TaczClientAccess.screen(client) == null && canDefuse(client.player);
    }

    public static void startTick(Minecraft client) {
        if (!shouldStealInventoryKey(client)) return;
        while (client.options.keyInventory.consumeClick()) {
            // swallow the inventory open
        }
    }

    public static void endTick(Minecraft client) {
        LocalPlayer player = client.player;
        boolean can = InputExtraCheck.isInGame() && canDefuse(player);
        boolean down = can && client.options.keyInventory.isDown();
        if (down && !holding) {
            holding = true;
            NetworkHandler.sendToServer(new ClientMessageBombDefuse());
        } else if (holding && !down) {
            holding = false;
            NetworkHandler.sendToServer(new ClientMessageBombCancelDefuse());
        }
    }

    private static boolean canDefuse(LocalPlayer player) {
        return player != null && BridgeBombClient.canHoldDefuse(player);
    }
}
