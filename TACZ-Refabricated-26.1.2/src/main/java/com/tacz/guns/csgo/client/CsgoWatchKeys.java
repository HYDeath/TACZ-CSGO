package com.tacz.guns.csgo.client;

import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoAction;
import com.tacz.guns.network.message.ClientMessageCsgoPin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Watching as in CS2: the keys to shoot and to aim go to the next player and to the one before,
 * those with a number to the player at this place, jump looks from behind.
 */
public final class CsgoWatchKeys {
    /** Stays from one death to the next, until the match is over. */
    private static boolean behind;
    /** The view from behind is ours to take back. */
    private static boolean turned;

    private CsgoWatchKeys() {}

    /** An older server knows only the key to sneak. */
    static boolean available() {
        return ClientPlayNetworking.canSend(ClientMessageCsgoPin.TYPE.payloadType());
    }

    private static boolean watching(Minecraft client) {
        return client.player != null && client.player.isSpectator() && client.getCameraEntity() instanceof Player other && other != client.player;
    }

    /** Before the game looks at its keys. */
    public static void takeKeys(Minecraft client) {
        if (!MatchHud.active() || client.player == null || !client.player.isSpectator()) return;
        if (available()) {
            if (pressed(client.options.keyAttack)) ask("next");
            if (pressed(client.options.keyUse)) ask("prev");
        }
        // The game would open its menu of players for them.
        KeyMapping[] numbers = client.options.keyHotbarSlots;
        for (int i = 0; i < numbers.length; i++) {
            if (!pressed(numbers[i]) || !available()) continue;
            UUID wanted = numbered(CsgoMatchHudState.sideOf(client.player.getUUID()), CsgoMatchHudState.counterTerrorists(), CsgoMatchHudState.terrorists(), i);
            if (wanted != null) ask(wanted.toString());
        }
        if (!watching(client)) return;
        if (pressed(client.options.keyJump) | pressed(client.options.keyTogglePerspective)) behind = !behind;
        show(client);
    }

    /**
     * The first key is for the leftmost face at the top of the screen of those one may watch. The counter-terrorists
     * stand left of the clock, their first one next to it.
     *
     * @param side 2 for somebody who does not play
     * @return null for a key without a living player
     */
    static UUID numbered(int side, List<CsgoMatchHudState.Face> left, List<CsgoMatchHudState.Face> right, int index) {
        List<CsgoMatchHudState.Face> all = new ArrayList<>();
        if (side != 0) all.addAll(left.reversed());
        if (side != 1) all.addAll(right);
        return index < all.size() && all.get(index).alive() ? all.get(index).id() : null;
    }

    /** Once per tick, also outside of a match. */
    public static void tick(Minecraft client) {
        if (!CsgoNametagHider.matchActive()) behind = false;
        show(client);
    }

    private static void show(Minecraft client) {
        boolean wanted = behind && watching(client);
        if (wanted == turned && (!wanted || client.options.getCameraType() == CameraType.THIRD_PERSON_BACK)) return;
        turned = wanted;
        client.options.setCameraType(wanted ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON);
    }

    private static void ask(String whom) {
        NetworkHandler.sendToServer(new ClientMessageCsgoAction("watch", whom, UUID.randomUUID()));
    }

    /** One step for one tick, however often the key came down in it. */
    private static boolean pressed(KeyMapping key) {
        boolean pressed = false;
        while (key.consumeClick()) pressed = true;
        return pressed;
    }
}
