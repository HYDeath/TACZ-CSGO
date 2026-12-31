package com.tacz.guns.util;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;

@Environment(EnvType.CLIENT)
public final class InputExtraCheck {
    public static boolean isInGame() {
        Minecraft mc = Minecraft.getInstance();
        // 不能是加载界面
        if (mc.gui.overlay() != null) {
            return false;
        }
        // 死了什么都不能用；比赛里没有死亡界面来挡
        if (mc.player != null && mc.player.isDeadOrDying()) {
            return false;
        }
        // 不能打开任何 GUI
        if (com.tacz.guns.client.compat.TaczClientAccess.screen(mc) != null) {
            return false;
        }
        // 脚本化的测试客户端在后台跑，不抓鼠标
        if (cn.sh1rocu.tacz.client.TestCode.plays()) {
            return true;
        }
        // 当前窗口捕获鼠标操作
        if (!mc.mouseHandler.isMouseGrabbed()) {
            return false;
        }
        // 选择了当前窗口
        return mc.isWindowActive();
    }
}
