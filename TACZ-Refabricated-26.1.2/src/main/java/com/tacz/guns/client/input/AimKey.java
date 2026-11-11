package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.gameplay.ClientAimCapability;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.config.client.KeyConfig;
import com.tacz.guns.network.message.ClientMessagePlayerZoom;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

@Environment(EnvType.CLIENT)
public class AimKey {
   public static final KeyMapping AIM_KEY = new KeyMapping("key.tacz.aim.desc", Type.MOUSE, 1, TaczKeyCategory.CATEGORY);

   public static void onAimPress(InputEvent.MouseButton.Post event) {
      if (InputExtraCheck.isInGame() && AIM_KEY.matchesMouse(new MouseButtonEvent(0.0, 0.0, new MouseButtonInfo(event.getButton(), event.getModifiers())))) {
         LocalPlayer player = Minecraft.getInstance().player;
         if (player == null || player.isSpectator()) {
            return;
         }

         if (!(player instanceof IClientPlayerGunOperator operator)) {
            return;
         }

         if (ClientAimCapability.canAim(player.getMainHandItem())) {
            if (handleMagnifiedScopeAim(player, operator, event.getAction() == 1)) {
               return;
            }

            boolean action = true;
            if (!KeyConfig.HOLD_TO_AIM.get()) {
               action = !operator.isAim();
            }

            if (event.getAction() == 1) {
               IClientPlayerGunOperator.fromLocalPlayer(player).aim(action);
            }

            if (KeyConfig.HOLD_TO_AIM.get() && event.getAction() == 0) {
               IClientPlayerGunOperator.fromLocalPlayer(player).aim(false);
            }
         }
      }
   }

   public static void onAimHoldingPreInput(Minecraft client) {
      if (KeyConfig.HOLD_TO_AIM.get()) {
         Minecraft mc = Minecraft.getInstance();
         boolean press = AIM_KEY.isDown();
         if (InputExtraCheck.isInGame()) {
            LocalPlayer player = mc.player;
            if (player == null || player.isSpectator()) {
               return;
            }

            if (!(player instanceof IClientPlayerGunOperator operator)) {
               return;
            }

            if (getMagnifiedScope(player.getMainHandItem()) != null) {
               return;
            }

            if (operator.isAim() && press) {
               return;
            }

            if (!operator.isAim() && !press) {
               return;
            }

            if (ClientAimCapability.canAim(player.getMainHandItem())) {
               IClientPlayerGunOperator.fromLocalPlayer(player).aim(press);
            }
         }
      }
   }

   public static boolean onAimControllerPress(boolean isPress) {
      if (!InputExtraCheck.isInGame()) {
         return false;
      }

      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null || player.isSpectator()) {
         return false;
      }

      if (player instanceof IClientPlayerGunOperator operator) {
         if (!ClientAimCapability.canAim(player.getMainHandItem())) {
            return false;
         }

         if (handleMagnifiedScopeAim(player, operator, isPress)) {
            return true;
         }

         boolean action = true;
         if (!KeyConfig.HOLD_TO_AIM.get()) {
            action = !operator.isAim();
         }

         if (isPress) {
            IClientPlayerGunOperator.fromLocalPlayer(player).aim(action);
            return true;
         } else if (KeyConfig.HOLD_TO_AIM.get()) {
            IClientPlayerGunOperator.fromLocalPlayer(player).aim(false);
            return true;
         } else {
            return false;
         }
      } else {
         return false;
      }
   }

   private static boolean handleMagnifiedScopeAim(LocalPlayer player, IClientPlayerGunOperator operator, boolean isPress) {
      ItemStack stack = player.getMainHandItem();
      ClientAttachmentIndex index = getMagnifiedScope(stack);
      if (index == null) {
         return false;
      }

      if (!isPress) {
         return true;
      }

      if (!operator.isAim()) {
         operator.aim(true);
         return true;
      }

      IGun gun = IGun.getIGunOrNull(stack);
      int zoomCount = index.getZoom().length;
      int current = gun.getScopeZoomNumber(stack);
      if (Math.floorMod(current, zoomCount) < zoomCount - 1) {
         ClientPlayNetworking.send(new ClientMessagePlayerZoom());
      } else {
         if (zoomCount > 1) {
            ClientPlayNetworking.send(new ClientMessagePlayerZoom());
         }

         operator.aim(false);
      }

      return true;
   }

   private static ClientAttachmentIndex getMagnifiedScope(ItemStack stack) {
      IGun gun = IGun.getIGunOrNull(stack);
      if (gun == null) {
         return null;
      }

      Identifier scopeId = gun.getAttachmentId(stack, AttachmentType.SCOPE);
      if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
         scopeId = gun.getBuiltInAttachmentId(stack, AttachmentType.SCOPE);
      }

      if (DefaultAssets.isEmptyAttachmentId(scopeId)) {
         return null;
      }

      ClientAttachmentIndex index = TimelessAPI.getClientAttachmentIndex(scopeId).orElse(null);
      return index != null && index.isMagnifiedScope() ? index : null;
   }

   public static void cancelAim(Minecraft mc) {
      LocalPlayer player = mc.player;
      if (player instanceof IClientPlayerGunOperator operator) {
         if (operator.isAim() && (!InputExtraCheck.isInGame() || player.isSpectator() || !ClientAimCapability.canAim(player.getMainHandItem()))) {
            IClientPlayerGunOperator.fromLocalPlayer(player).aim(false);
         }
      }
   }
}
