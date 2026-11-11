package com.tacz.guns.compat.ar;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * Accelerated Rendering 在 MC 26.1.2 无对应版本。
 * 骨架实现：shouldAccelerate 恒为 false，所有代码走原版渲染路径；
 * 待 AR 出 26.1.x 版本后在此填充实调用。
 */
public class ARCompat {
    public static void init() {
    }

    public static boolean shouldAccelerate() {
        return false;
    }

    public static boolean isAccelerated(VertexConsumer consumer) {
        return false;
    }

    public static void renderLaser(VertexConsumer builder, float z, float width, boolean fadeOut, PoseStack poseStack, int color) {
    }

    public static void setRenderLayer(int layer) {
    }

    public static void resetRenderLayer() {
    }

    public static void setRenderBeforeFunction(Runnable runnable) {
    }

    public static void resetRenderBeforeFunction() {
    }

    public static void setRenderAfterFunction(Runnable runnable) {
    }

    public static void resetRenderAfterFunction() {
    }

    public static void disableAcceleration() {
    }

    public static void resetAcceleration() {
    }

    public static void setRenderingLevel() {
    }

    public static void resetRenderingLevel() {
    }
}
