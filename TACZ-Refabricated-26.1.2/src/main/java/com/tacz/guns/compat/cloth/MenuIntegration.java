package com.tacz.guns.compat.cloth;

import net.minecraft.client.gui.screens.Screen;

/**
 * Cloth Config 在 MC 26.1.2 无对应版本，暂返回 null（配置键不打开界面）。
 */
public class MenuIntegration {
    public static Screen getConfigScreen(Screen parent) {
        return null;
    }
}
