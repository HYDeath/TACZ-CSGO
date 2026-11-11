package com.tacz.guns.client.compat;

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
import net.minecraft.world.item.component.SwingAnimation;

/**
 * Minecraft 26.3 accessors: screen/camera moved, MultiBufferSource is a compatibility type.
 */
@Environment(EnvType.CLIENT)
public final class TaczClientAccess {
    private TaczClientAccess() {}

    public static Screen screen(Minecraft mc) {
        return mc == null || mc.gui == null ? null : mc.gui.screen();
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        if (mc != null && mc.gui != null) {
            mc.gui.setScreen(screen);
        }
    }

    public static Camera mainCamera(Minecraft mc) {
        return mc.gameRenderer.mainCamera();
    }

    /**
     * 每次返回新的 BufferSource。不能共享：它背后是一块原生内存分配器，
     * 渲染嵌套调用时内层 endBatch 会释放外层还在写的缓冲，导致访问冲突。
     */
    public static MultiBufferSource.BufferSource bufferSource() {
        return MultiBufferSource.immediate(256);
    }

    public static int legacyColor(ChatFormatting formatting) {
        TextColor color = TextColor.fromLegacyFormat(formatting);
        return color == null ? 0xFFFFFF : color.getValue();
    }

    public static boolean hideGui(Minecraft mc) {
        return mc != null && mc.gui != null && mc.gui.overlay() != null;
    }

    public static void swing(LivingEntity entity, InteractionHand hand) {
        if (entity != null) {
            entity.swing(hand, SwingAnimation.DEFAULT, true);
        }
    }
}
