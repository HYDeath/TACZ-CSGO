package com.tacz.guns.csgo.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoWalk;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;

/** CS2 walk: report the key to the server and forbid sprint. Speed is server-authoritative. */
@Environment(EnvType.CLIENT)
public final class CsgoWalkKey {
    public static final float WALK_SCALE = 0.77f;
    public static final WalkMapping WALK_KEY = new WalkMapping();

    private static boolean lastSent;
    private static int heartbeatTicks;

    private CsgoWalkKey() {}

    public static boolean held() {
        Minecraft client = Minecraft.getInstance();
        if (com.tacz.guns.client.compat.TaczClientAccess.screen(client) == null && client.getWindow() != null && physicallyDown(client)) {
            return true;
        }
        return WALK_KEY.isDown();
    }

    private static boolean physicallyDown(Minecraft client) {
        InputConstants.Key bound = WALK_KEY.boundKey();
        if (bound == null) return false;
        return TaczKeys.physicallyDown(client, bound);
    }

    public static boolean shouldScale() {
        return CsgoNametagHider.matchActive() && held();
    }

    public static void tick() {
        boolean match = CsgoNametagHider.matchActive();
        boolean walking = match && held();
        heartbeatTicks++;
        if (walking != lastSent || (match && heartbeatTicks >= 10)) {
            lastSent = walking;
            heartbeatTicks = 0;
            NetworkHandler.sendToServer(new ClientMessageCsgoWalk(walking));
        }
        if (!match) {
            heartbeatTicks = 0;
        }
    }

    public static void apply(LocalPlayer player) {
        if (player == null || player.input == null) return;
        if (!CsgoNametagHider.matchActive()) return;
        Input keys = player.input.keyPresses;
        if (keys != null && keys.sprint()) {
            player.input.keyPresses = new Input(
                    keys.forward(), keys.backward(), keys.left(), keys.right(),
                    keys.jump(), keys.shift(), false);
        }
        player.setSprinting(false);
    }

    public static final class WalkMapping extends KeyMapping {
        private WalkMapping() {
            super("key.tacz.csgo_walk.desc",
                    InputConstants.getKey("key.keyboard.left.control").getType(),
                    InputConstants.getKey("key.keyboard.left.control").getValue(),
                    com.tacz.guns.client.input.TaczKeyCategory.CATEGORY);
        }

        public InputConstants.Key boundKey() {
            return this.key;
        }
    }
}
