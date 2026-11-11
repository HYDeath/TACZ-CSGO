package com.tacz.guns.csgo.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.time.Instant;

@Environment(EnvType.CLIENT)
public final class CsgoClientDebug {
    public static final String BUILD_STAMP = Instant.now().toString();

    private CsgoClientDebug() {}

    public static void dump() {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player == null) return;
        String held = player.getMainHandItem().isEmpty()
                ? "empty"
                : String.valueOf(player.getMainHandItem().getItem());
        player.sendSystemMessage(Component.literal(
                "[csgodebug] walkKeyDown=" + CsgoWalkKey.WALK_KEY.isDown()
                        + " walkHeld=" + CsgoWalkKey.held()
                        + " matchActive=" + CsgoNametagHider.matchActive()
                        + " hudPhase=" + CsgoMatchHudState.phase()
                        + " held=" + held
                        + " build=" + BUILD_STAMP));
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            player.sendSystemMessage(Component.literal("[csgodebug] MOVEMENT_SPEED missing"));
            return;
        }
        player.sendSystemMessage(Component.literal(String.format(
                "[csgodebug] speed base=%.5f value=%.5f",
                speed.getBaseValue(), speed.getValue())));
        if (speed.getModifiers().isEmpty()) {
            player.sendSystemMessage(Component.literal("[csgodebug] modifiers=none"));
            return;
        }
        for (AttributeModifier modifier : speed.getModifiers()) {
            player.sendSystemMessage(Component.literal(
                    "[csgodebug] mod " + modifier.id()
                            + " op=" + modifier.operation()
                            + " amount=" + String.format(java.util.Locale.ROOT, "%.4f", modifier.amount())));
        }
    }
}
