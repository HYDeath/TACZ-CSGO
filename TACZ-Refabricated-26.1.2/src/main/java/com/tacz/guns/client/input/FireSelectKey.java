package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;

@Environment(EnvType.CLIENT)
public class FireSelectKey {
   public static final KeyMapping FIRE_SELECT_KEY = new KeyMapping("key.tacz.fire_select.desc", Type.KEYSYM, 71, TaczKeyCategory.CATEGORY);

   public static void onFireSelectKeyPress(InputEvent.Key event) {
      if (InputExtraCheck.isInGame()
         && event.getAction() == 1
         && FIRE_SELECT_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
         doFireSelectLogic();
      }
   }

   public static void onFireSelectMousePress(InputEvent.MouseButton.Post event) {
      if (InputExtraCheck.isInGame()
         && event.getAction() == 1
         && FIRE_SELECT_KEY.matchesMouse(new MouseButtonEvent(0.0, 0.0, new MouseButtonInfo(event.getButton(), event.getModifiers())))) {
         doFireSelectLogic();
      }
   }

   public static boolean onFireSelectControllerPress(boolean isPress) {
      if (InputExtraCheck.isInGame() && isPress) {
         LocalPlayer player = Minecraft.getInstance().player;
         if (player == null || player.isSpectator()) {
            return false;
         }

         if (IGun.mainHandHoldGun(player)) {
            IClientPlayerGunOperator.fromLocalPlayer(player).fireSelect();
            return true;
         }
      }

      return false;
   }

   private static void doFireSelectLogic() {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null && !player.isSpectator()) {
         if (IGun.mainHandHoldGun(player)) {
            IClientPlayerGunOperator.fromLocalPlayer(player).fireSelect();
         }
      }
   }
}
