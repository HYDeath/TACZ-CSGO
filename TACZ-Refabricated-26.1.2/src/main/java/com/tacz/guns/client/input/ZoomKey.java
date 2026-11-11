package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.network.message.ClientMessagePlayerZoom;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;

@Environment(EnvType.CLIENT)
public class ZoomKey {
   public static final KeyMapping ZOOM_KEY = new KeyMapping("key.tacz.zoom.desc", Type.KEYSYM, 90, TaczKeyCategory.CATEGORY);

   public static void onZoomKeyPress(InputEvent.Key event) {
      if (InputExtraCheck.isInGame() && event.getAction() == 1 && ZOOM_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
         doZoomLogic();
      }
   }

   public static void onZoomMousePress(InputEvent.MouseButton.Post event) {
      if (InputExtraCheck.isInGame()
         && event.getAction() == 1
         && ZOOM_KEY.matchesMouse(new MouseButtonEvent(0.0, 0.0, new MouseButtonInfo(event.getButton(), event.getModifiers())))) {
         doZoomLogic();
      }
   }

   public static boolean onZoomControllerPress(boolean isPress) {
      if (InputExtraCheck.isInGame() && isPress) {
         LocalPlayer player = Minecraft.getInstance().player;
         if (player == null || player.isSpectator()) {
            return false;
         }

         IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
         if (operator.isAim()) {
            ClientPlayNetworking.send(new ClientMessagePlayerZoom());
            return true;
         }
      }

      return false;
   }

   private static void doZoomLogic() {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null && !player.isSpectator()) {
         IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
         if (operator.isAim()) {
            ClientPlayNetworking.send(new ClientMessagePlayerZoom());
         }
      }
   }
}
