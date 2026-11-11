package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.compat.lrtactical.MeleeAction;
import com.tacz.guns.compat.lrtactical.MeleeCompatClient;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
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
public class MeleeKey {
   public static final KeyMapping MELEE_KEY = new KeyMapping("key.tacz.melee.desc", Type.KEYSYM, 86, TaczKeyCategory.CATEGORY);

   public static void onMeleeKeyPress(InputEvent.Key event) {
      if (InputExtraCheck.isInGame() && event.getAction() == 1 && MELEE_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
         doMeleeLogic();
      }
   }

   public static void onMeleeMousePress(InputEvent.MouseButton.Post event) {
      if (InputExtraCheck.isInGame()
         && event.getAction() == 1
         && MELEE_KEY.matchesMouse(new MouseButtonEvent(0.0, 0.0, new MouseButtonInfo(event.getButton(), event.getModifiers())))) {
         doMeleeLogic();
      }
   }

   public static boolean onMeleeControllerPress(boolean isPress) {
      return InputExtraCheck.isInGame() && isPress && tryMelee();
   }

   private static void doMeleeLogic() {
      tryMelee();
   }

   private static boolean tryMelee() {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null || player.isSpectator()) {
         return false;
      }

      if (MeleeCompatItem.isCompatItem(player.getMainHandItem())) {
         return MeleeCompatClient.melee(MeleeAction.LEFT);
      }

      IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
      if (operator.isAim()) {
         return false;
      }

      operator.melee();
      return true;
   }
}
