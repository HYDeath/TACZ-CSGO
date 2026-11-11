package com.tacz.guns.compat.controllable;

import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.world.item.ItemStack;

/**
 * Controllable 在 MC 26.1.2 无对应版本，骨架空实现（无手柄震动反馈）。
 */
public class ControllableCompat {
    public static void init() {
    }

    public static void onGunShoot(ItemStack stack, FireMode fireMode) {
    }
}
