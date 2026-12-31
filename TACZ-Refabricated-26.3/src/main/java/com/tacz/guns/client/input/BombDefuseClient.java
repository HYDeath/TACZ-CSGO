package com.tacz.guns.client.input;

import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.compat.lrtactical.ClientMessageBombCancelDefuse;
import com.tacz.guns.compat.lrtactical.ClientMessageBombDefuse;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Near a planted C4, the inventory key (default E) is hold-to-defuse and
 * must not open the backpack. In a match the request is repeated while the key
 * is held; the server ignores it while a defuse is running.
 */
@Environment(EnvType.CLIENT)
public final class BombDefuseClient {
    /** The server says nothing when it refuses (still in the air, a mate is at it), so ask again. */
    private static final int RETRY_TICKS = 5;

    /** CS2 since 2025; the server has the same number. */
    private static final long AFTER_DEFUSE_MS = 150L;
    private static final float LOWER_PER_TICK = 0.25f;

    private static boolean holding;
    private static long letGoAt;
    private static float lowered;
    private static float loweredBefore;
    private static int retryTicks;

    private BombDefuseClient() {}

    public static boolean isHolding() {
        return holding;
    }

    /** In a match nobody aims or shoots while defusing, nor in the moment after it. */
    public static boolean handsBusy() {
        return Cs2Match.active && (holding || System.currentTimeMillis() - letGoAt < AFTER_DEFUSE_MS);
    }

    /** How far the weapon is down, 0 to 1. */
    public static float lowered(float partialTick) {
        return loweredBefore + (lowered - loweredBefore) * partialTick;
    }

    private static void lower(boolean down) {
        loweredBefore = lowered;
        lowered = Math.clamp(lowered + (down ? LOWER_PER_TICK : -LOWER_PER_TICK), 0.0f, 1.0f);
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
            retryTicks = 0;
            NetworkHandler.sendToServer(new ClientMessageBombDefuse());
        } else if (holding && !down) {
            holding = false;
            letGoAt = System.currentTimeMillis();
            NetworkHandler.sendToServer(new ClientMessageBombCancelDefuse());
        } else if (holding && Cs2Match.active && ++retryTicks >= RETRY_TICKS) {
            retryTicks = 0;
            NetworkHandler.sendToServer(new ClientMessageBombDefuse());
        }
        lower(holding && Cs2Match.active);
    }

    public static boolean canDefuse(LocalPlayer player) {
        return player != null && BridgeBombClient.canHoldDefuse(player);
    }
}
