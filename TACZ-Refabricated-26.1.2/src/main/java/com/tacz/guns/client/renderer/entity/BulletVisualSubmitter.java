package com.tacz.guns.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.model.BedrockAmmoModel;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.renderer.item.GunItemRendererWrapper;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.client.resource.index.ClientAmmoIndex;
import com.tacz.guns.config.client.RenderConfig;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

public final class BulletVisualSubmitter {
   private BulletVisualSubmitter() {
   }

   public static void submitNativeTracer(
      Identifier gunId,
      Identifier gunDisplayId,
      Identifier ammoId,
      @Nullable Entity shooter,
      Vec3 renderPosition,
      Vec3 velocity,
      int tickCount,
      float yaw,
      float pitch,
      boolean projectile,
      float tracerSize,
      PoseStack poseStack,
      SubmitNodeCollector collector,
      int packedLight
   ) {
      boolean firstPerson = shooter instanceof LocalPlayer && Minecraft.getInstance().options.getCameraType().isFirstPerson();
      if (!firstPerson || RenderConfig.FIRST_PERSON_BULLET_TRACER_ENABLE.get()) {
         if (projectile) {
            submitProjectileModel(ammoId, yaw, pitch, poseStack, collector, packedLight);
         }

         if (shooter != null && !(velocity.lengthSqr() <= 1.0E-8)) {
            double distanceToEye = renderPosition.distanceTo(shooter.getEyePosition());
            double trailLength = Math.min(0.85 * velocity.length(), distanceToEye * 0.8);
            if (!(trailLength <= 1.0E-4) && (tickCount >= 5 || !(distanceToEye <= 2.0))) {
               Optional<BedrockModel> model = EntityBulletRenderer.getModel();
               if (!model.isEmpty()) {
                  poseStack.pushPose();
                  if (firstPerson) {
                     Vector3f viewOffset = new Vector3f(GunItemRendererWrapper.muzzleRenderOffset);
                     if (isFiniteOffset(viewOffset)) {
                        viewOffset.rotate(Minecraft.getInstance().gameRenderer.getMainCamera().rotation());
                        double reducer = Math.max(0.0, 50.0 - distanceToEye) / 50.0;
                        poseStack.translate(viewOffset.x() * reducer, viewOffset.y() * reducer, viewOffset.z() * reducer);
                     }
                  }

                  poseStack.mulPose(Axis.YP.rotationDegrees(yaw - 180.0F));
                  poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
                  poseStack.translate(0.0, firstPerson ? 0.0 : -0.2, trailLength / 2.0);
                  float width = 0.005F * tracerSize * (float)Math.max(1.0, distanceToEye / 3.5);
                  poseStack.scale(width, width, (float)trailLength);
                  float[] color = resolveTracerColor(gunId, gunDisplayId, ammoId);
                  model.get()
                     .submit(
                        poseStack,
                        ItemDisplayContext.NONE,
                        collector,
                        RenderTypes.energySwirl(InternalAssetLoader.DEFAULT_BULLET_TEXTURE, 15.0F, 15.0F),
                        packedLight,
                        OverlayTexture.NO_OVERLAY,
                        color[0],
                        color[1],
                        color[2],
                        1.0F
                     );
                  poseStack.popPose();
               }
            }
         }
      }
   }

   public static void submitBridgeTrail(
      Identifier gunId,
      Identifier gunDisplayId,
      Identifier ammoId,
      Vec3 start,
      Vec3 end,
      boolean projectile,
      float tracerSize,
      PoseStack poseStack,
      SubmitNodeCollector collector,
      int packedLight
   ) {
      Vec3 delta = end.subtract(start);
      if (!(delta.lengthSqr() <= 1.0E-8)) {
         submitNativeTracer(
            gunId,
            gunDisplayId,
            ammoId,
            Minecraft.getInstance().player,
            start,
            delta,
            5,
            (float)Math.toDegrees(Math.atan2(delta.x, delta.z)),
            (float)Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance())),
            projectile,
            tracerSize,
            poseStack,
            collector,
            packedLight
         );
      }
   }

   private static boolean submitProjectileModel(Identifier ammoId, float yaw, float pitch, PoseStack poseStack, SubmitNodeCollector collector, int packedLight) {
      Optional<ClientAmmoIndex> ammo = TimelessAPI.getClientAmmoIndex(ammoId);
      if (ammo.isEmpty()) {
         return false;
      } else {
         BedrockAmmoModel model = ammo.get().getAmmoEntityModel();
         Identifier texture = ammo.get().getAmmoEntityTextureLocation();
         if (model != null && texture != null) {
            poseStack.pushPose();
            poseStack.mulPose(Axis.YP.rotationDegrees(yaw - 180.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
            poseStack.translate(0.0, 1.5, 0.0);
            poseStack.scale(-1.0F, -1.0F, 1.0F);
            model.submit(poseStack, ItemDisplayContext.GROUND, collector, RenderTypes.entityTranslucent(texture, true), packedLight, OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
            return true;
         } else {
            return false;
         }
      }
   }

   private static float[] resolveTracerColor(Identifier gunId, Identifier gunDisplayId, Identifier ammoId) {
      Optional<GunDisplayInstance> display = TimelessAPI.getGunDisplay(gunDisplayId, gunId);
      float[] color = display.map(GunDisplayInstance::getTracerColor).orElse(null);
      if (!validTracerColor(color)) {
         color = TimelessAPI.getClientAmmoIndex(ammoId).map(index -> index.getTracerColor()).orElse(null);
      }

      return validTracerColor(color) ? new float[]{color[0], color[1], color[2]} : new float[]{0.92F, 0.94F, 0.98F};
   }

   private static boolean validTracerColor(float @Nullable [] color) {
      if (color != null && color.length >= 3) {
         for (int i = 0; i < 3; i++) {
            if (!Float.isFinite(color[i]) || color[i] < 0.0F || color[i] > 1.0F) {
               return false;
            }
         }

         return true;
      } else {
         return false;
      }
   }

   private static boolean isFiniteOffset(Vector3f offset) {
      return Float.isFinite(offset.x())
         && Float.isFinite(offset.y())
         && Float.isFinite(offset.z())
         && Math.abs(offset.x()) <= 2.0F
         && Math.abs(offset.y()) <= 2.0F
         && Math.abs(offset.z()) <= 5.0F;
   }
}
