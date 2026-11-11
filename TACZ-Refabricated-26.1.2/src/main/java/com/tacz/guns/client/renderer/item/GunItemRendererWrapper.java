package com.tacz.guns.client.renderer.item;

import cn.sh1rocu.simplebedrockmodel.api.event.ViewportEvent.ComputeCameraAngles;
import com.google.common.base.Suppliers;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.animation.screen.RefitTransform;
import com.tacz.guns.client.animation.statemachine.GunAnimationStateContext;
import com.tacz.guns.client.event.CameraSetupEvent;
import com.tacz.guns.client.event.FirstPersonRenderContext;
import com.tacz.guns.client.event.FirstPersonRenderGunEvent;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.functional.MuzzleFlashRender;
import com.tacz.guns.client.model.functional.ShellRender;
import com.tacz.guns.client.render.scope.CsgoSniperScopeOverlay;
import com.tacz.guns.client.render.scope.ScopeRenderTypes;
import com.tacz.guns.client.renderer.other.ScopedViewStability;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.pojo.TransformScale;
import com.tacz.guns.client.util.TaczClientDiagnostics;
import com.tacz.guns.util.RenderDistance;
import com.tacz.guns.util.math.MathUtil;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.lang3.tuple.Pair;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public class GunItemRendererWrapper extends AnimateGeoItemRenderer<BedrockGunModel, GunAnimationStateContext> {
   private static final SlotModel SLOT_GUN_MODEL = new SlotModel();
   private static final Map<String, Long> RESOLUTION_DIAGNOSTIC_TIMES = new ConcurrentHashMap<>();
   private static final long RESOLUTION_DIAGNOSTIC_INTERVAL_NS = 5000000000L;
   private static BedrockGunModel lastModel = null;
   public static final Vector3f muzzleRenderOffset = new Vector3f();
   public static boolean IS_MAIN_HAND_SUBMIT = false;
   public static final Supplier<GunItemRendererWrapper> INSTANCE = Suppliers.memoize(GunItemRendererWrapper::new);

   public GunAnimationStateContext initContext(ItemStack stack, Player player, float partialTick) {
      GunAnimationStateContext context = new GunAnimationStateContext();
      this.updateContext(context, stack, player, partialTick);
      return context;
   }

   public void updateContext(GunAnimationStateContext context, ItemStack stack, Player player, float partialTick) {
      context.setPartialTicks(partialTick);
      context.setCurrentGunItem(stack);
   }

   @Override
   public void tryInit(ItemStack stack, Player player, float partialTick) {
      super.tryInit(stack, player, partialTick);
   }

   @Override
   public void tryExit(ItemStack stack, long putAwayTime) {
      LuaAnimationStateMachine<GunAnimationStateContext> stateMachine = this.getStateMachine(stack);
      if (stateMachine != null) {
         stateMachine.processContextIfExist(context -> {
            context.setPutAwayTime((float)putAwayTime / 1000.0F);
            context.setCurrentGunItem(stack);
         });
         if (stateMachine.isInitialized()) {
            stateMachine.trigger("put_away");
            stateMachine.exit();
            stateMachine.setExitingTime(putAwayTime + 50L);
         }
      }
   }

   @Override
   public long getPutAwayTime(ItemStack stack) {
      return stack.getItem() instanceof IGun iGun
         ? TimelessAPI.getCommonGunIndex(iGun.getGunId(stack)).map(index -> (long)(index.getGunData().getPutAwayTime() * 1000.0F)).orElse(0L)
         : 0L;
   }

   @Nullable
   @Override
   public LuaAnimationStateMachine<GunAnimationStateContext> getStateMachine(ItemStack stack) {
      return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getAnimationStateMachine).orElse(null);
   }

   public BedrockGunModel getModel(ItemStack stack) {
      return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getGunModel).orElse(null);
   }

   @Override
   public Identifier getTextureLocation(ItemStack stack) {
      return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getModelTexture).orElse(null);
   }

   @Override
   public void applyLevelCameraAnimation(ComputeCameraAngles event, ItemStack stack, LocalPlayer player) {
      if (stack.getItem() instanceof IGun iGun) {
         Optional.ofNullable(this.getModel(stack)).ifPresent(model -> {
            if (lastModel != model) {
               model.cleanCameraAnimationTransform();
               lastModel = model;
            }

            IClientPlayerGunOperator clientPlayerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
            float aimingProgress = clientPlayerGunOperator.getClientAimingProgress(partialTicks);
            float zoom = iGun.getAimingZoom(stack);
            float multiplier = ScopedViewStability.cameraAnimationMultiplier(aimingProgress, zoom);
            this.applyLevelCameraAnimation(event, stack, multiplier);
         });
      }
   }

   @Override
   public void applyItemInHandCameraAnimation(BeforeRenderHandEvent event, ItemStack stack, LocalPlayer player) {
      if (stack.getItem() instanceof IGun iGun) {
         Optional.ofNullable(this.getModel(stack)).ifPresent(model -> {
            PoseStack poseStack = event.getPoseStack();
            IClientPlayerGunOperator clientPlayerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
            float aimingProgress = clientPlayerGunOperator.getClientAimingProgress(partialTicks);
            float zoom = iGun.getAimingZoom(stack);
            float multiplier = ScopedViewStability.cameraAnimationMultiplier(aimingProgress, zoom);
            Quaternionf quaternion = MathUtil.multiplyQuaternion(model.getCameraAnimationObject().rotationQuaternion, multiplier);
            if (Float.isFinite(quaternion.x()) && Float.isFinite(quaternion.y()) && Float.isFinite(quaternion.z()) && Float.isFinite(quaternion.w())) {
               poseStack.mulPose(quaternion);
            }

            model.cleanCameraAnimationTransform();
         });
      }
   }

   @Override
   public void renderFirstPerson(
      LocalPlayer player, ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int light, float partialTick
   ) {
      if (stack.getItem() instanceof IGun) {
         TimelessAPI.getGunDisplay(stack)
            .ifPresent(
               display -> {
                  BedrockGunModel gunModel = display.getGunModel();
                  LuaAnimationStateMachine<GunAnimationStateContext> animationStateMachine = display.getAnimationStateMachine();
                  if (gunModel != null) {
                     if (animationStateMachine != null) {
                        animationStateMachine.processContextIfExist(context -> this.updateContext(context, stack, player, partialTick));
                        animationStateMachine.update();
                     }

                     poseStack.pushPose();
                     Matrix4f handBasePose = new Matrix4f(poseStack.last().pose());

                     try {
                        if (!CsgoSniperScopeOverlay.shouldHideViewmodel(player, stack)) {
                           float xRotOffset = Mth.lerp(partialTick, player.xBobO, player.xBob);
                           float yRotOffset = Mth.lerp(partialTick, player.yBobO, player.yBob);
                           float xRot = player.getViewXRot(partialTick) - xRotOffset;
                           float yRot = player.getViewYRot(partialTick) - yRotOffset;
                           poseStack.mulPose(Axis.XP.rotationDegrees(xRot * -0.1F));
                           poseStack.mulPose(Axis.YP.rotationDegrees(yRot * -0.1F));
                           BedrockPart swayRoot = gunModel.getRootNode();
                           boolean reloadBlocking = IClientPlayerGunOperator.fromLocalPlayer(player).getDataHolder().isReloadBlockingActions();
                           if (swayRoot != null && !reloadBlocking) {
                              xRot = (float)Math.tanh(xRot / 25.0F) * 25.0F;
                              yRot = (float)Math.tanh(yRot / 25.0F) * 25.0F;
                              swayRoot.offsetX += yRot * 0.1F / 16.0F / 3.0F;
                              swayRoot.offsetY += -xRot * 0.1F / 16.0F / 3.0F;
                              swayRoot.additionalQuaternion.mul(Axis.XP.rotationDegrees(xRot * 0.05F));
                              swayRoot.additionalQuaternion.mul(Axis.YP.rotationDegrees(yRot * 0.05F));
                           }

                           poseStack.translate(0.0F, 1.5F, 0.0F);
                           poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
                           FirstPersonRenderGunEvent.applyFirstPersonGunTransform(player, stack, poseStack, gunModel, partialTick);
                           boolean muzzleFlashIsSelf = MuzzleFlashRender.isSelf;
                           boolean shellIsSelf = ShellRender.isSelf;
                           boolean renderHand = gunModel.getRenderHand();
                           MuzzleFlashRender.isSelf = true;
                           ShellRender.isSelf = true;

                           try {
                              if (RefitTransform.getOpeningProgress() != 0.0F) {
                                 gunModel.setRenderHand(false);
                              }

                              ScopeRenderTypes.beginViewmodelSubmission();
                              RenderType renderType = display.enablesTransparency()
                                 ? RenderTypes.entityTranslucent(display.getModelTexture())
                                 : RenderTypes.entityCutout(display.getModelTexture());
                              FirstPersonRenderContext.runWithCollector(
                                 submitNodeCollector,
                                 () -> gunModel.render(poseStack, stack, ctx, renderType, display.getModelTexture(), light, OverlayTexture.NO_OVERLAY)
                              );
                              cacheMuzzlePosition(poseStack, gunModel, handBasePose);
                              gunModel.cleanAnimationTransform();
                              return;
                           } finally {
                              gunModel.setRenderHand(renderHand);
                              MuzzleFlashRender.isSelf = muzzleFlashIsSelf;
                              ShellRender.isSelf = shellIsSelf;
                           }
                        }

                        gunModel.cleanAnimationTransform();
                     } finally {
                        poseStack.popPose();
                        if (submitNodeCollector == null) {
                           gunModel.cleanAnimationTransform();
                        }
                     }
                  }
               }
            );
      }
   }

   private static void cacheMuzzlePosition(PoseStack poseStack, BedrockGunModel gunModel, Matrix4f handBasePose) {
      if (gunModel.getMuzzleFlashPosPath() == null) {
         muzzleRenderOffset.zero();
      } else {
         poseStack.pushPose();

         for (BedrockPart bedrockPart : gunModel.getMuzzleFlashPosPath()) {
            bedrockPart.translateAndRotateAndScale(poseStack);
         }

         Matrix4f socketPose = new Matrix4f(poseStack.last().pose());
         poseStack.popPose();
         Vector3f basePosition = handBasePose.getTranslation(new Vector3f());
         Vector3f viewOffset = socketPose.getTranslation(new Vector3f()).sub(basePosition);
         Matrix3f baseRotation = handBasePose.get3x3(new Matrix3f());
         float scaleX = baseRotation.getColumn(0, new Vector3f()).length();
         float scaleY = baseRotation.getColumn(1, new Vector3f()).length();
         float scaleZ = baseRotation.getColumn(2, new Vector3f()).length();
         if (scaleX > 1.0E-6F && scaleY > 1.0E-6F && scaleZ > 1.0E-6F) {
            baseRotation.m00(baseRotation.m00() / scaleX).m01(baseRotation.m01() / scaleX).m02(baseRotation.m02() / scaleX);
            baseRotation.m10(baseRotation.m10() / scaleY).m11(baseRotation.m11() / scaleY).m12(baseRotation.m12() / scaleY);
            baseRotation.m20(baseRotation.m20() / scaleZ).m21(baseRotation.m21() / scaleZ).m22(baseRotation.m22() / scaleZ);
         }

         baseRotation.transpose().transform(viewOffset);
         double itemRenderFov = CameraSetupEvent.ITEM_MODEL_FOV_DYNAMICS.get();
         double levelRenderFov = CameraSetupEvent.WORLD_FOV_DYNAMICS.get();
         if (Double.isFinite(itemRenderFov) && Double.isFinite(levelRenderFov) && itemRenderFov > 1.0 && levelRenderFov > 1.0) {
            double itemTan = Math.tan(itemRenderFov / 2.0 * Math.PI / 180.0);
            double worldTan = Math.tan(levelRenderFov / 2.0 * Math.PI / 180.0);
            if (worldTan > 1.0E-6 && Double.isFinite(itemTan / worldTan)) {
               viewOffset.z = (float)(viewOffset.z * itemTan / worldTan);
            }
         }

         if (Float.isFinite(viewOffset.x()) && Float.isFinite(viewOffset.y()) && Float.isFinite(viewOffset.z())) {
            muzzleRenderOffset.set(viewOffset);
         } else {
            muzzleRenderOffset.zero();
         }
      }
   }

   @Override
   public void renderByItem(
      @Nonnull ItemStack stack,
      @Nonnull ItemDisplayContext transformType,
      @Nonnull PoseStack poseStack,
      @Nonnull MultiBufferSource pBuffer,
      int pPackedLight,
      int pPackedOverlay
   ) {
      if (stack.getItem() instanceof IGun) {
         poseStack.pushPose();
         TimelessAPI.getGunDisplay(stack).ifPresentOrElse(gunIndex -> {
            Identifier requestedGunId = ((IGun)stack.getItem()).getGunId(stack);
            Identifier requestedDisplayId = ((IGun)stack.getItem()).getGunDisplayId(stack);
            BedrockGunModel resolvedModel = gunIndex.getGunModel();
            Identifier resolvedTexture = gunIndex.getModelTexture();
            logResolutionDiagnostic(requestedGunId, requestedDisplayId, gunIndex, resolvedModel, resolvedTexture, transformType);
            if (transformType != ItemDisplayContext.FIRST_PERSON_LEFT_HAND && transformType != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND) {
               if (transformType != ItemDisplayContext.THIRD_PERSON_LEFT_HAND || IS_MAIN_HAND_SUBMIT) {
                  if (transformType == ItemDisplayContext.GUI) {
                     renderSlotTexture(poseStack, pBuffer, pPackedLight, pPackedOverlay, gunIndex.getSlotTexture());
                  } else {
                     Pair<BedrockGunModel, Identifier> lodModel = gunIndex.getLodModel();
                     BedrockGunModel gunModel;
                     Identifier gunTexture;
                     if (lodModel != null && !RenderDistance.inRenderHighPolyModelDistance(poseStack)) {
                        gunModel = (BedrockGunModel)lodModel.getLeft();
                        gunTexture = (Identifier)lodModel.getRight();
                     } else {
                        gunModel = gunIndex.getGunModel();
                        gunTexture = gunIndex.getModelTexture();
                     }

                     if (gunModel == null) {
                        renderSlotTexture(poseStack, pBuffer, pPackedLight, pPackedOverlay, gunIndex.getSlotTexture());
                     } else {
                        poseStack.translate(0.5, 2.0, 0.5);
                        poseStack.scale(-1.0F, -1.0F, 1.0F);
                        applyPositioningTransform(transformType, gunIndex.getTransform().getScale(), gunModel, poseStack);
                        applyScaleTransform(transformType, gunIndex.getTransform().getScale(), poseStack);
                        RenderType renderType = RenderTypes.entityCutout(gunTexture);
                        gunModel.render(poseStack, stack, transformType, renderType, pPackedLight, pPackedOverlay);
                     }
                  }
               }
            }
         }, () -> renderSlotTexture(poseStack, pBuffer, pPackedLight, pPackedOverlay, MissingTextureAtlasSprite.getLocation()));
         poseStack.popPose();
      }
   }

   private static void logResolutionDiagnostic(
      Identifier requestedGunId,
      Identifier requestedDisplayId,
      GunDisplayInstance display,
      BedrockGunModel model,
      Identifier texture,
      ItemDisplayContext context
   ) {
      if (TaczClientDiagnostics.isEnabled()) {
         String key = requestedGunId + "|" + requestedDisplayId + "|" + context;
         long now = System.nanoTime();
         Long previous = RESOLUTION_DIAGNOSTIC_TIMES.putIfAbsent(key, now);
         if (previous == null || now - previous >= 5000000000L) {
            RESOLUTION_DIAGNOSTIC_TIMES.put(key, now);
            GunMod.LOGGER
               .info(
                  "[TACZ-DIAG][gun-render-resolve] requestedGunId={} requestedDisplayId={} resolvedDisplayId={} modelIdentity={} modelResource={} textureResource={} context={}",
                  new Object[]{
                     requestedGunId,
                     requestedDisplayId,
                     display.getDisplayId(),
                     model == null ? "null" : System.identityHashCode(model),
                     display.getModelResource(),
                     texture,
                     context
                  }
               );
         }
      }
   }

   private static void renderSlotTexture(PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay, Identifier texture) {
      poseStack.translate(0.5, 1.5, 0.5);
      poseStack.mulPose(Axis.ZN.rotationDegrees(180.0F));
      VertexConsumer buffer = bufferSource.getBuffer(RenderTypes.entityTranslucent(texture));
      SLOT_GUN_MODEL.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, 1.0F, 1.0F, 1.0F, 1.0F);
   }

   private static void applyPositioningTransform(ItemDisplayContext transformType, TransformScale scale, BedrockGunModel model, PoseStack poseStack) {
      switch (transformType) {
         case FIXED:
            applyPositioningNodeTransform(model.getFixedOriginPath(), poseStack, scale.getFixed());
            break;
         case GROUND:
            applyPositioningNodeTransform(model.getGroundOriginPath(), poseStack, scale.getGround());
            break;
         case THIRD_PERSON_RIGHT_HAND:
         case THIRD_PERSON_LEFT_HAND:
            applyPositioningNodeTransform(model.getThirdPersonHandOriginPath(), poseStack, scale.getThirdPerson());
      }
   }

   private static void applyScaleTransform(ItemDisplayContext transformType, TransformScale scale, PoseStack poseStack) {
      if (scale != null) {
         Vector3f vector3f = null;
         switch (transformType) {
            case FIXED:
               vector3f = scale.getFixed();
               break;
            case GROUND:
               vector3f = scale.getGround();
               break;
            case THIRD_PERSON_RIGHT_HAND:
            case THIRD_PERSON_LEFT_HAND:
               vector3f = scale.getThirdPerson();
         }

         if (vector3f != null) {
            poseStack.translate(0.0, 1.5, 0.0);
            poseStack.scale(vector3f.x(), vector3f.y(), vector3f.z());
            poseStack.translate(0.0, -1.5, 0.0);
         }
      }
   }

   private static void applyPositioningNodeTransform(List<BedrockPart> nodePath, PoseStack poseStack, Vector3f scale) {
      if (nodePath != null) {
         if (scale == null) {
            scale = new Vector3f(1.0F, 1.0F, 1.0F);
         }

         poseStack.translate(0.0, 1.5, 0.0);

         for (int i = nodePath.size() - 1; i >= 0; i--) {
            BedrockPart t = nodePath.get(i);
            poseStack.mulPose(Axis.XN.rotation(t.xRot));
            poseStack.mulPose(Axis.YN.rotation(t.yRot));
            poseStack.mulPose(Axis.ZN.rotation(t.zRot));
            if (t.getParent() != null) {
               poseStack.translate(-t.x * scale.x() / 16.0F, -t.y * scale.y() / 16.0F, -t.z * scale.z() / 16.0F);
            } else {
               poseStack.translate(-t.x * scale.x() / 16.0F, (1.5F - t.y / 16.0F) * scale.y(), -t.z * scale.z() / 16.0F);
            }
         }

         poseStack.translate(0.0, -1.5, 0.0);
      }
   }
}
