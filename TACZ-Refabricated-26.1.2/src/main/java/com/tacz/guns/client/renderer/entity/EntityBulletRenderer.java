package com.tacz.guns.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.model.BedrockAmmoModel;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.renderer.item.GunItemRendererWrapper;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.entity.EntityKineticBullet;
import java.util.Optional;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

public class EntityBulletRenderer extends EntityRenderer<EntityKineticBullet, EntityBulletRenderer.State> {
   public EntityBulletRenderer(Context pContext) {
      super(pContext);
   }

   public static Optional<BedrockModel> getModel() {
      return InternalAssetLoader.getBedrockModel(InternalAssetLoader.DEFAULT_BULLET_MODEL);
   }

   public EntityBulletRenderer.State createRenderState() {
      return new EntityBulletRenderer.State();
   }

   public void extractRenderState(EntityKineticBullet bullet, EntityBulletRenderer.State state, float partialTicks) {
      super.extractRenderState(bullet, state, partialTicks);
      state.gunId = bullet.getGunId();
      state.gunDisplayId = bullet.getGunDisplayId();
      state.ammoId = bullet.getAmmoId();
      state.tracerColorOverride = bullet.getTracerColorOverride().orElse(null);
      state.isTracerAmmo = bullet.isTracerAmmo();
      state.tracerSizeOverride = bullet.getTracerSizeOverride();
      state.yRotO = bullet.yRotO;
      state.yRot = bullet.getYRot();
      state.xRotO = bullet.xRotO;
      state.xRot = bullet.getXRot();
      state.partialTicks = partialTicks;
      state.position = bullet.getPosition(partialTicks);
      state.previousPosition = new Vec3(bullet.xOld, bullet.yOld, bullet.zOld);
      state.deltaMovementLength = bullet.getDeltaMovement().length();
      state.tickCount = bullet.tickCount;
      Entity shooter = bullet.getOwner();
      state.shooter = shooter;
      if (shooter != null) {
         state.shooterEyePosition = shooter.getEyePosition(partialTicks);
         state.shooterEyePositionNoPartial = shooter.getEyePosition();
      }

      state.isFirstPerson = this.entityRenderDispatcher.options.getCameraType().isFirstPerson() && shooter instanceof LocalPlayer;
      state.firstPersonRenderOffset = bullet.getFirstPersonRenderOffset();
      state.cameraXRot = bullet.getCameraXRot();
      state.cameraYRot = bullet.getCameraYRot();
      if (state.isFirstPerson) {
         Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
         Vector3f currentOffset = new Vector3f(GunItemRendererWrapper.muzzleRenderOffset);
         Vector3f smoothedOffset = state.firstPersonRenderOffset;
         if (isFiniteOffset(currentOffset)) {
            if (smoothedOffset != null && isFiniteOffset(smoothedOffset)) {
               smoothedOffset = new Vector3f(smoothedOffset).lerp(currentOffset, 0.35F);
            } else {
               smoothedOffset = currentOffset;
            }

            bullet.setFirstPersonRenderOffset(smoothedOffset);
         }

         bullet.setCameraXRot(camera.xRot());
         bullet.setCameraYRot(camera.yRot());
         state.firstPersonRenderOffset = smoothedOffset;
         state.cameraXRot = camera.xRot();
         state.cameraYRot = camera.yRot();
      }
   }

   private static boolean isFiniteOffset(Vector3f offset) {
      return offset != null
         && Float.isFinite(offset.x())
         && Float.isFinite(offset.y())
         && Float.isFinite(offset.z())
         && Math.abs(offset.x()) <= 2.0F
         && Math.abs(offset.y()) <= 2.0F
         && Math.abs(offset.z()) <= 5.0F;
   }

   public void submit(EntityBulletRenderer.State state, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, CameraRenderState cameraRenderState) {
      int packedLight = state.lightCoords;
      Optional<GunDisplayInstance> display = TimelessAPI.getGunDisplay(state.gunDisplayId, state.gunId);
      float[] tracerColor = state.tracerColorOverride;
      if (tracerColor == null && display.isPresent()) {
         tracerColor = display.get().getTracerColor();
      }

      float[] resolvedDisplayTracerColor = validTracerColor(tracerColor);
      TimelessAPI.getClientAmmoIndex(state.ammoId)
         .ifPresent(
            ammoIndex -> {
               BedrockAmmoModel ammoEntityModel = ammoIndex.getAmmoEntityModel();
               Identifier textureLocation = ammoIndex.getAmmoEntityTextureLocation();
               if (ammoEntityModel != null && textureLocation != null) {
                  poseStack.pushPose();
                  poseStack.mulPose(Axis.YP.rotationDegrees(Mth.rotLerp(state.partialTicks, state.yRotO, state.yRot) - 180.0F));
                  poseStack.mulPose(Axis.XP.rotationDegrees(Mth.rotLerp(state.partialTicks, state.xRotO, state.xRot)));
                  poseStack.translate(0.0, 1.5, 0.0);
                  poseStack.scale(-1.0F, -1.0F, 1.0F);
                  ammoEntityModel.submit(
                     poseStack,
                     ItemDisplayContext.GROUND,
                     submitNodeCollector,
                     RenderTypes.entityTranslucent(textureLocation, true),
                     packedLight,
                     OverlayTexture.NO_OVERLAY
                  );
                  poseStack.popPose();
               }
            }
         );
      if (state.isTracerAmmo) {
         float[] bridgeTracerColor = resolvedDisplayTracerColor != null
            ? resolvedDisplayTracerColor
            : TimelessAPI.getClientAmmoIndex(state.ammoId).map(ammoIndex -> validTracerColor(ammoIndex.getTracerColor())).orElse(null);
         if (bridgeTracerColor == null) {
            bridgeTracerColor = new float[]{0.92F, 0.94F, 0.98F};
         }

         this.submitTracerAmmo(state, bridgeTracerColor, poseStack, submitNodeCollector, packedLight);
      }
   }

   private static float @Nullable [] validTracerColor(float @Nullable [] color) {
      if (color != null && color.length >= 3) {
         for (int i = 0; i < 3; i++) {
            if (!Float.isFinite(color[i]) || color[i] < 0.0F || color[i] > 1.0F) {
               return null;
            }
         }

         return new float[]{color[0], color[1], color[2]};
      } else {
         return null;
      }
   }

   public void submitTracerAmmo(EntityBulletRenderer.State state, float[] tracerColor, PoseStack poseStack, SubmitNodeCollector collector, int packedLight) {
      getModel()
         .ifPresent(
            model -> {
               Entity shooter = state.shooter;
               if (shooter == null) {
                  shooter = Minecraft.getInstance().player;
               }

               if (shooter != null) {
                  boolean isFirstPerson = state.isFirstPerson;
                  if (!isFirstPerson || RenderConfig.FIRST_PERSON_BULLET_TRACER_ENABLE.get()) {
                     poseStack.pushPose();
                     float width = 0.008F;
                     Vec3 bulletPosition = state.position;
                     double trailLength = 0.85 * state.deltaMovementLength;
                     double disToEye = bulletPosition.distanceTo(shooter.getEyePosition());
                     trailLength = Math.min(trailLength, disToEye * 0.8);
                     if (isFirstPerson) {
                        Vector3f offset = state.firstPersonRenderOffset;
                        double offsetReducer = Math.max(0.0, 50.0 - disToEye) / 50.0;
                        if (offset != null
                           && Float.isFinite(offset.x())
                           && Float.isFinite(offset.y())
                           && Float.isFinite(offset.z())
                           && Math.abs(offset.x()) <= 2.0F
                           && Math.abs(offset.y()) <= 2.0F
                           && Math.abs(offset.z()) <= 5.0F) {
                           Vector3f worldOffset = new Vector3f(offset).rotate(Minecraft.getInstance().gameRenderer.getMainCamera().rotation());
                           poseStack.translate(worldOffset.x() * offsetReducer, worldOffset.y() * offsetReducer, worldOffset.z() * offsetReducer);
                        }
                     }

                     width *= state.tracerSizeOverride;
                     width *= (float)Math.max(1.0, disToEye / 3.5);
                     poseStack.mulPose(Axis.YP.rotationDegrees(Mth.rotLerp(state.partialTicks, state.yRotO, state.yRot) - 180.0F));
                     poseStack.mulPose(Axis.XP.rotationDegrees(Mth.rotLerp(state.partialTicks, state.xRotO, state.xRot)));
                     poseStack.translate(0.0, isFirstPerson ? 0.0 : -0.2, trailLength / 2.0);
                     poseStack.scale(width, width, (float)trailLength);
                     double bulletDistance = bulletPosition.distanceTo(shooter.getEyePosition());
                     if (trailLength > 1.0E-4 && (state.tickCount >= 5 || bulletDistance > 2.0)) {
                        RenderType type = RenderTypes.energySwirl(InternalAssetLoader.DEFAULT_BULLET_TEXTURE, 15.0F, 15.0F);
                        model.submit(
                           poseStack,
                           ItemDisplayContext.NONE,
                           collector,
                           type,
                           packedLight,
                           OverlayTexture.NO_OVERLAY,
                           tracerColor[0],
                           tracerColor[1],
                           tracerColor[2],
                           1.0F
                        );
                     }

                     poseStack.popPose();
                  }
               }
            }
         );
   }

   protected int getBlockLightLevel(@NotNull EntityKineticBullet entityBullet, @NotNull BlockPos blockPos) {
      return 15;
   }

   public boolean shouldRender(EntityKineticBullet bullet, Frustum camera, double pCamX, double pCamY, double pCamZ) {
      Vec3 current = bullet.position();
      Vec3 previous = new Vec3(bullet.xOld, bullet.yOld, bullet.zOld);
      Vec3 velocityTail = current.subtract(bullet.getDeltaMovement());
      double minX = Math.min(current.x, Math.min(previous.x, velocityTail.x));
      double minY = Math.min(current.y, Math.min(previous.y, velocityTail.y));
      double minZ = Math.min(current.z, Math.min(previous.z, velocityTail.z));
      double maxX = Math.max(current.x, Math.max(previous.x, velocityTail.x));
      double maxY = Math.max(current.y, Math.max(previous.y, velocityTail.y));
      double maxZ = Math.max(current.z, Math.max(previous.z, velocityTail.z));
      AABB aabb = new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.5);
      if (aabb.hasNaN() || aabb.getSize() == 0.0) {
         aabb = new AABB(bullet.getX() - 2.0, bullet.getY() - 2.0, bullet.getZ() - 2.0, bullet.getX() + 2.0, bullet.getY() + 2.0, bullet.getZ() + 2.0);
      }

      return camera.isVisible(aabb);
   }

   public static class State extends EntityRenderState {
      public Identifier gunId;
      public Identifier gunDisplayId;
      public Identifier ammoId;
      @Nullable
      public float[] tracerColorOverride;
      public boolean isTracerAmmo;
      public float tracerSizeOverride;
      public float yRotO;
      public float yRot;
      public float xRotO;
      public float xRot;
      public float partialTicks;
      public Vec3 position;
      public Vec3 previousPosition;
      public double deltaMovementLength;
      public int tickCount;
      public Entity shooter;
      public Vec3 shooterEyePosition;
      public Vec3 shooterEyePositionNoPartial;
      public boolean isFirstPerson;
      public Vector3f firstPersonRenderOffset;
      public float cameraXRot;
      public float cameraYRot;
   }
}
