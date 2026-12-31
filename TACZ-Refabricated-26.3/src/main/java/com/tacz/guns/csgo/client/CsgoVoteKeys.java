package com.tacz.guns.csgo.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoAction;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.UUID;

/** F1 and F2 answer a vote as in CS2, or what somebody has put there. They have their own meaning again as soon as the answer is given. */
public final class CsgoVoteKeys {
    public static final KeyMapping YES_KEY = TaczKeys.create("key.tacz.csgo_vote_yes.desc", "key.keyboard.f1");
    public static final KeyMapping NO_KEY = TaczKeys.create("key.tacz.csgo_vote_no.desc", "key.keyboard.f2");

    private CsgoVoteKeys() {}

    /** What the caller wants, after their name. */
    static String what(CsgoCalls.Vote vote) {
        return switch (vote.issue()) {
            case TIMEOUT -> " 请求暂停";
            case SURRENDER -> " 想投降";
            case KICK -> " 想请 " + vote.target() + " 离开比赛";
        };
    }

    static void answer(boolean yes) { NetworkHandler.sendToServer(new ClientMessageCsgoAction("vote", yes ? "yes" : "no", UUID.randomUUID())); }

    /** @return whether the key belongs to the vote and the game must not see it */
    public static boolean takes(Minecraft client, int key, int action) {
        if (action != InputConstants.PRESS || !on(YES_KEY, key) && !on(NO_KEY, key) || !asked(client)) return false;
        answer(on(YES_KEY, key));
        return true;
    }

    private static boolean on(KeyMapping mapping, int key) {
        InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(mapping);
        return !mapping.isUnbound() && bound.getType() != InputConstants.Type.MOUSE && bound.getValue() == key;
    }

    private static boolean asked(Minecraft client) {
        CsgoCalls.Vote vote = CsgoCalls.state().vote();
        return vote != null && vote.own() == 0 && MatchHud.active() && TaczClientAccess.screen(client) == null;
    }

    /** At the end of a tick: a button of the mouse comes this way. A press without a vote is not kept for the next one. */
    public static void tick(Minecraft client) {
        boolean yes = false;
        boolean no = false;
        while (YES_KEY.consumeClick()) yes = true;
        while (NO_KEY.consumeClick()) no = true;
        if ((yes || no) && asked(client)) answer(yes);
    }

    /** How to answer. */
    static String keys() { return name(YES_KEY) + " 同意 · " + name(NO_KEY) + " 反对"; }

    private static String name(KeyMapping key) { return key.isUnbound() ? "（没有按键）" : key.getTranslatedKeyMessage().getString(); }
}
