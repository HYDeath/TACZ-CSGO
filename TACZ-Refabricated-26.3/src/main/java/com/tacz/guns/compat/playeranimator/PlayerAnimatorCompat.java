package com.tacz.guns.compat.playeranimator;

import com.tacz.guns.client.resource.GunDisplayInstance;
import net.minecraft.world.entity.LivingEntity;

import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;

import java.util.function.Consumer;

/**
 * Player Animator 在 MC 26.1.2 无对应版本。骨架实现：
 * isInstalled/hasPlayerAnimator3rd 恒 false，第三人称动画走原版 vanilla 路径。
 */
public class PlayerAnimatorCompat {
    public static void init() {
    }

    public static boolean isInstalled() {
        return false;
    }

    public static boolean hasPlayerAnimator3rd(LivingEntity entity, GunDisplayInstance display) {
        return false;
    }

    public static void playAnimation(LivingEntity entity, GunDisplayInstance display, float limbSwingAmount) {
    }

    public static void stopAllAnimation(LivingEntity entity) {
    }

    public static void registerReloadListener(Consumer<IdentifiableResourceReloadListener> register) {
    }
}
