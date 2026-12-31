package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.gui.GunRefitScreen;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import org.lwjgl.glfw.GLFW;

import static com.tacz.guns.util.InputExtraCheck.isInGame;

@Environment(EnvType.CLIENT)
public class RefitKey {
    public static final KeyMapping REFIT_KEY = TaczKeys.create("key.tacz.refit.desc", "key.keyboard.keypad.6");

    public static void onRefitPress(InputEvent.Key event) {
        if (event.isPress() && REFIT_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null || player.isSpectator()) {
                return;
            }
            if (isInGame()) {
                // In a match the parts of a gun belong to it.
                if (com.tacz.guns.csgo.client.CsgoNametagHider.matchActive()) return;
                if (IGun.mainHandHoldGun(player) && com.tacz.guns.client.compat.TaczClientAccess.screen(Minecraft.getInstance()) == null) {
                    IGun iGun = IGun.getIGunOrNull(player.getMainHandItem());
                    if (iGun != null && iGun.hasAttachmentLock(player.getMainHandItem())) {
                        return;
                    }
                    com.tacz.guns.client.compat.TaczClientAccess.setScreen(Minecraft.getInstance(), new GunRefitScreen());
                }
            } else if (com.tacz.guns.client.compat.TaczClientAccess.screen(Minecraft.getInstance()) instanceof GunRefitScreen refitScreen) {
                refitScreen.onClose();
            }
        }
    }
}
