package com.tacz.guns.client.compat;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;

/**
 * Minecraft 26.1.2 accessors. Screen and camera still live on Minecraft / GameRenderer.
 */
@Environment(EnvType.CLIENT)
public final class TaczClientAccess {
    private TaczClientAccess() {}

    public static Screen screen(Minecraft mc) {
        return mc == null ? null : mc.screen;
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        if (mc != null) {
            mc.setScreen(screen);
        }
    }

    public static Camera mainCamera(Minecraft mc) {
        return mc.gameRenderer.getMainCamera();
    }

    /** 每次返回新的 BufferSource，不共享原生内存分配器。 */
    public static MultiBufferSource.BufferSource bufferSource() {
        return MultiBufferSource.immediate(new ByteBufferBuilder(256));
    }

    public static int legacyColor(ChatFormatting formatting) {
        TextColor color = TextColor.fromLegacyFormat(formatting);
        return color == null ? 0xFFFFFF : color.getValue();
    }

    public static boolean hideGui(Minecraft mc) {
        return mc != null && mc.options.hideGui;
    }

    public static void swing(LivingEntity entity, InteractionHand hand) {
        if (entity != null) {
            entity.swing(hand);
        }
    }
}
