package com.tacz.guns.client.renderer.other;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.state.level.CameraEntityRenderState;
import net.minecraft.util.Mth;

public class GunHurtBobTweak {
   private static long hurtByGunTimeStamp = -1L;
   private static float lastTweakMultiplier = 0.05F;

   public static boolean onHurtBobTweak(CameraEntityRenderState entityRenderState, PoseStack matrixStack) {
      if (System.currentTimeMillis() - hurtByGunTimeStamp > 500L) {
         return false;
      }

      float zRot = entityRenderState.hurtTime;
      if (zRot < 0.0F) {
         return true;
      }

      zRot /= entityRenderState.hurtDuration;
      zRot = Mth.sin(zRot * zRot * zRot * zRot * (float) Math.PI);
      float yRot = entityRenderState.hurtDir;
      yRot *= lastTweakMultiplier;
      zRot *= lastTweakMultiplier;
      matrixStack.mulPose(Axis.YP.rotationDegrees(-yRot));
      matrixStack.mulPose(Axis.XP.rotationDegrees(-zRot * 14.0F));
      matrixStack.mulPose(Axis.YP.rotationDegrees(yRot));
      return true;
   }

   public static void markTimestamp(float tweakMultiplier) {
      hurtByGunTimeStamp = System.currentTimeMillis();
      lastTweakMultiplier = tweakMultiplier;
   }
}
