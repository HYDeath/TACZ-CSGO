package com.tacz.guns.client.gameplay;

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.builder.GunDurability;
import com.tacz.guns.client.input.InteractKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Attack input for gun-pack knives (cs2knife, mcs2 knives): TACZ "guns" whose
 * only attack is the gun melee.
 *
 * <p>Left click is the light slash, right click the heavy stab, and holding
 * either button repeats it. The intervals mirror the server (TACZ-Server-Bridge
 * {@code KnifeDamage}), which is the authority: the client only avoids sending
 * swings the server would drop, so the animation and the hits stay in step.
 */
public final class KnifeGunClient {
    public static final int LIGHT = 0;
    public static final int HEAVY = 1;
    // These knives have one attack animation (about 1.03 s) whose blade lands roughly half way
    // through. A new swing may not start before the strike has been seen: light waits for the
    // strike, heavy for the whole animation. Same numbers as the Bridge's KnifeDamage.
    public static final long LIGHT_INTERVAL_MS = 700L;
    public static final long HEAVY_INTERVAL_MS = 1_050L;

    private static long nextSwingAt;
    private static long lastIntervalMs;
    private static int pendingAction = LIGHT;
    private static boolean packetSent;
    private static int swingCount;

    private KnifeGunClient() {}

    /** Hold-to-repeat. Call once per client tick. */
    public static void tick() {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player == null || client.options == null || !holdsKnifeGun(player)) return;
        if (client.options.keyAttack.isDown()) {
            swing(LIGHT);
        } else if (client.options.keyUse.isDown() && !InteractKey.INTERACT_KEY.isDown()) {
            swing(HEAVY);
        }
    }

    /** @return true when a swing was started */
    public static boolean swing(int action) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.isSpectator() || player.isDeadOrDying() || player.getHealth() <= 0.0f) {
            return false;
        }
        // Holding the defuse key keeps the knife still; the server would drop the swing anyway.
        if (com.tacz.guns.client.input.BombDefuseClient.isHolding()) return false;
        long now = System.currentTimeMillis();
        if (now < nextSwingAt) return false;
        pendingAction = action == HEAVY ? HEAVY : LIGHT;
        packetSent = false;
        try {
            IClientPlayerGunOperator.fromLocalPlayer(player).melee();
        } finally {
            pendingAction = LIGHT;
        }
        if (!packetSent) return false;
        swingCount++;
        lastIntervalMs = action == HEAVY ? HEAVY_INTERVAL_MS : LIGHT_INTERVAL_MS;
        nextSwingAt = now + lastIntervalMs;
        return true;
    }

    /** The action of the swing being sent. Called where the melee packet is built. */
    public static int takeAction() {
        packetSent = true;
        return pendingAction;
    }

    public static boolean holdsKnifeGun(LocalPlayer player) {
        return GunDurability.isMeleeGun(player.getMainHandItem());
    }

    /** 1 right after a swing, falling to 0 when the next one is allowed. */
    public static float cooldownProgress() {
        if (lastIntervalMs <= 0L) return 0.0f;
        long remain = nextSwingAt - System.currentTimeMillis();
        if (remain <= 0L) return 0.0f;
        return Math.min(1.0f, remain / (float) lastIntervalMs);
    }

    /** Swings started since the client launched. For the dev self-check. */
    public static int swingCount() {
        return swingCount;
    }

    public static void clear() {
        nextSwingAt = 0L;
        lastIntervalMs = 0L;
        pendingAction = LIGHT;
        packetSent = false;
    }
}
