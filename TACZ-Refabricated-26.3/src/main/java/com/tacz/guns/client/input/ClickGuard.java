package com.tacz.guns.client.input;

/**
 * 记录最近一次 GUI 点击时间。单独放在这里，避免按钮 Mixin 去初始化枪械逻辑类。
 */
public final class ClickGuard {
    public static volatile long lastClickMs = -1L;

    private ClickGuard() {
    }
}
