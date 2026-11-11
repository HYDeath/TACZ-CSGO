package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.gui.GunRefitScreen;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;

@Environment(EnvType.CLIENT)
public class RefitKey {
   public static final KeyMapping REFIT_KEY = new KeyMapping("key.tacz.refit.desc", Type.KEYSYM, 326, TaczKeyCategory.CATEGORY);

   public static void onRefitPress(InputEvent.Key event) {
      if (event.getAction() == 1 && REFIT_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
         LocalPlayer player = Minecraft.getInstance().player;
         if (player == null || player.isSpectator()) {
            return;
         }

         if (InputExtraCheck.isInGame()) {
            if (IGun.mainHandHoldGun(player) && Minecraft.getInstance().screen == null) {
               IGun iGun = IGun.getIGunOrNull(player.getMainHandItem());
               if (iGun != null && iGun.hasAttachmentLock(player.getMainHandItem())) {
                  return;
               }

               Minecraft.getInstance().setScreen(new GunRefitScreen());
            }
         } else if (Minecraft.getInstance().screen instanceof GunRefitScreen refitScreen) {
            refitScreen.onClose();
         }
      }
   }
}
