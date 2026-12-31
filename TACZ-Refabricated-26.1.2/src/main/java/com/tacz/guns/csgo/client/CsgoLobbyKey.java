package com.tacz.guns.csgo.client;

import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.network.message.ClientMessageCsgoAction;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;

public final class CsgoLobbyKey {
    public static final KeyMapping OPEN_KEY = TaczKeys.create("key.tacz.csgo_lobby.desc", "key.keyboard.m");
    private CsgoLobbyKey() {}

    /** Whether this server has matches; elsewhere the key is not ours. */
    public static boolean available() {
        return ClientPlayNetworking.canSend(ClientMessageCsgoAction.TYPE.payloadType());
    }
}
