package com.tacz.guns.client.input;

import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.gameplay.LocalPlayerSprint;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.compat.controllable.ControllableCompat;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

@Environment(EnvType.CLIENT)
public class ShootKey {
   public static final KeyMapping SHOOT_KEY = new KeyMapping("key.tacz.shoot.desc", Type.MOUSE, 0, TaczKeyCategory.CATEGORY);
   private static boolean lastTimeShootSuccess = false;
   private static boolean controllerShootDown = false;
   private static boolean pendingSprintShot = false;

   public static void autoShoot(Minecraft mc, boolean isPhaseEnd) {
      if (isPhaseEnd && InputExtraCheck.isInGame()) {
         LocalPlayerSprint.stopSprint = false;
         LocalPlayer player = mc.player;
         if (player != null && !player.isSpectator()) {
            ItemStack mainHandItem = player.getMainHandItem();
            if (mainHandItem.getItem() instanceof IGun iGun) {
               FireMode fireMode = iGun.getFireMode(mainHandItem);
               boolean isBurstAuto = fireMode == FireMode.BURST
                  && TimelessAPI.getCommonGunIndex(iGun.getGunId(mainHandItem))
                     .map(index -> index.getGunData().getBurstData().isContinuousShoot())
                     .orElse(false);
               IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
               IGunOperator syncedOperator = IGunOperator.fromLivingEntity(player);
               boolean isShootDown = SHOOT_KEY.isDown() || controllerShootDown;
               boolean canContinuouslyShoot = fireMode == FireMode.AUTO || isBurstAuto;
               if (isShootDown && syncedOperator.getSynSprintTime() > 0.0F) {
                  pendingSprintShot = true;
                  LocalPlayerSprint.stopSprint = true;
                  player.setSprinting(false);
                  return;
               }

               boolean shouldAttemptShot = isShootDown && (!pendingSprintShot || syncedOperator.getSynSprintTime() <= 0.0F);
               boolean shouldCharge = shouldAttemptShot && (canContinuouslyShoot || !lastTimeShootSuccess);
               if (operator.chargeShoot(shouldCharge)) {
                  LocalPlayerSprint.stopSprint = true;
                  if (!canContinuouslyShoot && lastTimeShootSuccess) {
                     return;
                  }

                  ShootResult result = operator.shoot();
                  if (result == ShootResult.SUCCESS) {
                     pendingSprintShot = false;
                     lastTimeShootSuccess = true;
                     ControllableCompat.onGunShoot(mainHandItem, fireMode);
                  } else if (result != ShootResult.IS_SPRINTING) {
                     pendingSprintShot = false;
                  }
               }

               if (isShootDown) {
                  LocalPlayerSprint.stopSprint = true;
               } else {
                  pendingSprintShot = false;
                  lastTimeShootSuccess = false;
                  SoundPlayManager.resetDryFireSound();
               }
            }
         }
      }
   }

   public static boolean shootControllerTick(boolean isShootDown) {
      controllerShootDown = isShootDown;
      return false;
   }
}
