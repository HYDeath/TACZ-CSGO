package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.modifier.JsonProperty;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.IFunctionalSubmitter;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.render.scope.ScopeRenderTypes;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.pojo.display.gun.MuzzleFlash;
import com.tacz.guns.client.util.TaczClientDiagnostics;
import com.tacz.guns.compat.iris.IrisCompat;
import com.tacz.guns.resource.index.CommonAttachmentIndex;
import com.tacz.guns.resource.modifier.custom.SilenceModifier;
import com.tacz.guns.util.RenderHelper;
import it.unimi.dsi.fastutil.Pair;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class MuzzleFlashRender implements IFunctionalSubmitter {
   private static final SlotModel MUZZLE_FLASH_MODEL = new SlotModel(true);
   private static final long TIME_RANGE = 50L;
   public static boolean isSelf = false;
   private static long shootTimeStamp = -1L;
   private static boolean muzzleFlashStartMark = false;
   private static float muzzleFlashRandomRotate = 0.0F;
   private static Matrix3f muzzleFlashNormal = new Matrix3f();
   private static Matrix4f muzzleFlashPose = new Matrix4f();
   private final BedrockGunModel bedrockGunModel;

   public MuzzleFlashRender(BedrockGunModel bedrockGunModel) {
      this.bedrockGunModel = bedrockGunModel;
   }

   public static void onShoot() {
      shootTimeStamp = System.currentTimeMillis();
      muzzleFlashStartMark = true;
      muzzleFlashRandomRotate = (float)(Math.random() * 360.0);
      TaczClientDiagnostics.infoEvery("muzzle-flash", "on-shoot", 500L, "onShoot timestamp={}", shootTimeStamp);
   }

   private static void renderMissingFlash(BedrockGunModel model, PoseStack poseStack, ItemDisplayContext transformType, int light, int overlay) {
      SubmitNodeCollector collector = RenderHelper.getCurrentHandSubmitNodeCollector();
      RenderType renderType = RenderTypes.entityTranslucent(MissingTextureAtlasSprite.getLocation());
      if (collector != null) {
         submitFlashGeometry(collector, poseStack, renderType, 0.35F, -1.0F, light, overlay);
      } else {
         if (!transformType.firstPerson()) {
            BufferSource source = Minecraft.getInstance().renderBuffers().bufferSource();
            renderFlashGeometry(poseStack, source.getBuffer(renderType), 0.35F, -1.0F, light, overlay);
            if (!IrisCompat.endBatch(source)) {
               source.endBatch();
            }
         }
      }
   }

   public static void renderFirstPerson(PoseStack poseStack, BedrockGunModel bedrockModel, ItemStack currentGunItem, int light, int overlay) {
      if (!IrisCompat.isRenderShadow() && RenderHelper.hasCurrentSubmitNodeCollector()) {
         long time = System.currentTimeMillis() - shootTimeStamp;
         if (time <= 50L) {
            List<BedrockPart> muzzlePath = bedrockModel.getMuzzleFlashPosPath();
            if (muzzlePath == null) {
               TaczClientDiagnostics.warnEvery("muzzle-flash", "missing-node", 3000L, "using root fallback for first-person flash: gun={}", currentGunItem);
               renderIfNotSilenced(currentGunItem, bedrockModel, poseStack, time, light, overlay, false);
            } else {
               PoseStack muzzlePose = new PoseStack();
               muzzlePose.last().normal().set(poseStack.last().normal());
               muzzlePose.last().pose().set(poseStack.last().pose());

               for (BedrockPart part : muzzlePath) {
                  part.translateAndRotateAndScale(muzzlePose);
               }

               renderIfNotSilenced(currentGunItem, bedrockModel, muzzlePose, time, light, overlay, false);
            }
         }
      }
   }

   private static void renderMuzzleFlash(
      GunDisplayInstance display, PoseStack poseStack, BedrockGunModel bedrockModel, long time, int light, int overlay, boolean deferOnLegacy
   ) {
      MuzzleFlash muzzleFlash = display.getMuzzleFlash();
      if (muzzleFlash != null && muzzleFlash.getTexture() != null) {
         muzzleFlashNormal = new Matrix3f(poseStack.last().normal());
         muzzleFlashPose = new Matrix4f(poseStack.last().pose());
         muzzleFlashStartMark = false;
         if (!RenderHelper.hasCurrentSubmitNodeCollector() && deferOnLegacy) {
            bedrockModel.delegateRender(
               (poseStack1, vertexConsumer1, transformType1, delegateLight, delegateOverlay) -> doRender(delegateLight, delegateOverlay, muzzleFlash, time)
            );
         } else {
            doRender(light, overlay, muzzleFlash, time);
         }
      } else {
         TaczClientDiagnostics.warnEvery(
            "muzzle-flash", String.valueOf(display.getModelTexture()), 3000L, "missing muzzle flash texture for display texture={}", display.getModelTexture()
         );
         renderMissingFlash(bedrockModel, poseStack, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, light, overlay);
      }
   }

   private static void doRender(int light, int overlay, MuzzleFlash muzzleFlash, long time) {
      if (muzzleFlashNormal != null && muzzleFlashPose != null) {
         float scale = 0.5F * muzzleFlash.getScale();
         float scaleTime = 25.0F;
         scale = (float)time < scaleTime ? scale * ((float)time / scaleTime) : scale;
         PoseStack poseStack = new PoseStack();
         poseStack.last().normal().mul(muzzleFlashNormal);
         poseStack.last().pose().mul(muzzleFlashPose);
         SubmitNodeCollector collector = RenderHelper.getCurrentHandSubmitNodeCollector();
         if (collector != null) {
            boolean clipToScopeExterior = ScopeRenderTypes.hasScheduledViewmodelAperture();
            RenderType backgroundType = clipToScopeExterior
               ? ScopeRenderTypes.flashTranslucentClipped(muzzleFlash.getTexture())
               : RenderTypes.entityTranslucent(muzzleFlash.getTexture());
            RenderType glowType = clipToScopeExterior
               ? ScopeRenderTypes.flashSwirlClipped(muzzleFlash.getTexture())
               : RenderTypes.energySwirl(muzzleFlash.getTexture(), 1.0F, 1.0F);
            TaczClientDiagnostics.infoEvery(
               "muzzle-flash",
               String.valueOf(muzzleFlash.getTexture()),
               1000L,
               "submit collector texture={} scale={} light={} overlay={}",
               muzzleFlash.getTexture(),
               scale,
               light,
               overlay
            );
            submitFlashGeometry(collector, poseStack, backgroundType, scale, -1.0F, light, overlay);
            submitFlashGeometry(collector, poseStack, glowType, scale / 2.0F, -0.9F, light, overlay);
         } else {
            BufferSource bufferSource = Minecraft.getInstance().renderBuffers().bufferSource();
            TaczClientDiagnostics.infoEvery(
               "muzzle-flash",
               muzzleFlash.getTexture() + ":fallback",
               1000L,
               "submit fallback texture={} scale={} light={} overlay={}",
               muzzleFlash.getTexture(),
               scale,
               light,
               overlay
            );
            renderFlashGeometry(poseStack, bufferSource.getBuffer(RenderTypes.entityTranslucent(muzzleFlash.getTexture())), scale, -1.0F, light, overlay);
            renderFlashGeometry(
               poseStack, bufferSource.getBuffer(RenderTypes.energySwirl(muzzleFlash.getTexture(), 1.0F, 1.0F)), scale / 2.0F, -0.9F, light, overlay
            );
            if (!IrisCompat.endBatch(bufferSource)) {
               bufferSource.endBatch();
            }
         }
      }
   }

   private static void submitFlashGeometry(
      SubmitNodeCollector collector, PoseStack poseStack, RenderType renderType, float scale, float yOffset, int light, int overlay
   ) {
      PoseStack snapshot = new PoseStack();
      snapshot.last().normal().set(poseStack.last().normal());
      snapshot.last().pose().set(poseStack.last().pose());
      collector.submitCustomGeometry(snapshot, renderType, (pose, buffer) -> renderFlashGeometry(snapshot, buffer, scale, yOffset, light, overlay));
   }

   private static void renderFlashGeometry(PoseStack poseStack, VertexConsumer buffer, float scale, float yOffset, int light, int overlay) {
      poseStack.pushPose();
      poseStack.scale(scale, scale, scale);
      poseStack.mulPose(Axis.ZP.rotationDegrees(muzzleFlashRandomRotate));
      poseStack.translate(0.0F, yOffset, 0.0F);
      MUZZLE_FLASH_MODEL.renderToBuffer(poseStack, buffer, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F);
      poseStack.popPose();
   }

   private static void renderIfNotSilenced(
      ItemStack currentGunItem, BedrockGunModel bedrockGunModel, PoseStack poseStack, long time, int light, int overlay, boolean deferOnLegacy
   ) {
      TimelessAPI.getGunDisplay(currentGunItem)
         .ifPresent(
            display -> {
               ItemStack muzzleAttachment = bedrockGunModel.getCurrentAttachmentItem().get(AttachmentType.MUZZLE);
               IAttachment iAttachment = IAttachment.getIAttachmentOrNull(muzzleAttachment);
               if (iAttachment == null) {
                  renderMuzzleFlash(display, poseStack, bedrockGunModel, time, light, overlay, deferOnLegacy);
               } else {
                  Identifier attachmentId = iAttachment.getAttachmentId(muzzleAttachment);
                  TimelessAPI.getCommonAttachmentIndex(attachmentId)
                     .ifPresentOrElse(
                        index -> {
                           Map<String, JsonProperty<?>> modifier = index.getData().getModifier();
                           if (modifier.get(SilenceModifier.ID) != null
                              && modifier.get(SilenceModifier.ID).getValue() instanceof Pair<?, ?> pair
                              && (Boolean)pair.right()) {
                              TaczClientDiagnostics.infoEvery(
                                 "muzzle-flash", attachmentId + ":silenced", 1000L, "skip silenced muzzle attachment={}", attachmentId
                              );
                           } else {
                              renderMuzzleFlash(display, poseStack, bedrockGunModel, time, light, overlay, deferOnLegacy);
                           }
                        },
                        () -> renderMuzzleFlash(display, poseStack, bedrockGunModel, time, light, overlay, deferOnLegacy)
                     );
               }
            }
         );
   }

   @Override
   public void extract(IFunctionalSubmitter.ExtractionContext context) {
      if (!IrisCompat.isRenderShadow() && (isSelf || context.displayContext() == null || !context.displayContext().firstPerson())) {
         long time = System.currentTimeMillis() - shootTimeStamp;
         if (time >= 0L && time <= 50L) {
            ItemStack currentGunItem = this.bedrockGunModel.getCurrentGunItem();
            GunDisplayInstance display = TimelessAPI.getGunDisplay(currentGunItem).orElse(null);
            if (display != null && display.getMuzzleFlash() != null) {
               ItemStack muzzleAttachment = this.bedrockGunModel.getCurrentAttachmentItem().get(AttachmentType.MUZZLE);
               IAttachment attachment = IAttachment.getIAttachmentOrNull(muzzleAttachment);
               if (attachment != null) {
                  CommonAttachmentIndex index = TimelessAPI.getCommonAttachmentIndex(attachment.getAttachmentId(muzzleAttachment)).orElse(null);
                  if (index != null) {
                     Map<String, JsonProperty<?>> modifier = index.getData().getModifier();
                     if (modifier.containsKey(SilenceModifier.ID)
                        && modifier.get(SilenceModifier.ID).getValue() instanceof Pair<?, ?> pair
                        && (Boolean)pair.right()) {
                        TaczClientDiagnostics.infoEvery(
                           "muzzle-flash",
                           attachment.getAttachmentId(muzzleAttachment) + ":silenced",
                           1000L,
                           "skip silenced muzzle attachment={}",
                           attachment.getAttachmentId(muzzleAttachment)
                        );
                        return;
                     }
                  }
               }

               MuzzleFlash flash = display.getMuzzleFlash();
               if (flash.getTexture() == null) {
                  TaczClientDiagnostics.warnEvery(
                     "muzzle-flash",
                     String.valueOf(display.getModelTexture()),
                     3000L,
                     "missing muzzle flash texture for display texture={}",
                     display.getModelTexture()
                  );
               } else {
                  float scale = 0.5F * flash.getScale();
                  float scaleTime = 25.0F;
                  if ((float)time < scaleTime) {
                     scale *= (float)time / scaleTime;
                  }

                  float frozenScale = scale;
                  float frozenRotation = muzzleFlashRandomRotate;
                  PoseStack frozenPose = context.poseStack();
                  int light = context.light();
                  int overlay = context.overlay();
                  muzzleFlashStartMark = false;
                  boolean clip = context.displayContext() != null && context.displayContext().firstPerson() && ScopeRenderTypes.hasScheduledViewmodelAperture();
                  RenderType backgroundType = clip
                     ? ScopeRenderTypes.flashTranslucentClipped(flash.getTexture())
                     : RenderTypes.entityTranslucent(flash.getTexture());
                  RenderType glowType = clip ? ScopeRenderTypes.flashSwirlClipped(flash.getTexture()) : RenderTypes.energySwirl(flash.getTexture(), 1.0F, 1.0F);
                  TaczClientDiagnostics.infoEvery(
                     "muzzle-flash",
                     String.valueOf(flash.getTexture()),
                     1000L,
                     "submit collector texture={} scale={} light={} overlay={}",
                     flash.getTexture(),
                     scale,
                     light,
                     overlay
                  );
                  context.add(
                     collector -> {
                        PoseStack backgroundPose = copyPose(frozenPose);
                        backgroundPose.scale(frozenScale, frozenScale, frozenScale);
                        backgroundPose.mulPose(Axis.ZP.rotationDegrees(frozenRotation));
                        backgroundPose.translate(0.0F, -1.0F, 0.0F);
                        collector.submitCustomGeometry(
                           backgroundPose,
                           backgroundType,
                           (pose, buffer) -> MUZZLE_FLASH_MODEL.renderToBuffer(backgroundPose, buffer, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F)
                        );
                        PoseStack glowPose = copyPose(frozenPose);
                        glowPose.scale(frozenScale / 2.0F, frozenScale / 2.0F, frozenScale / 2.0F);
                        glowPose.mulPose(Axis.ZP.rotationDegrees(frozenRotation));
                        glowPose.translate(0.0, -0.9, 0.0);
                        collector.submitCustomGeometry(
                           glowPose, glowType, (pose, buffer) -> MUZZLE_FLASH_MODEL.renderToBuffer(glowPose, buffer, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F)
                        );
                     }
                  );
               }
            }
         }
      }
   }

   private static PoseStack copyPose(PoseStack source) {
      PoseStack copy = new PoseStack();
      copy.last().pose().set(source.last().pose());
      copy.last().normal().set(source.last().normal());
      return copy;
   }

   @Override
   public void render(PoseStack poseStack, VertexConsumer vertexBuffer, ItemDisplayContext transformType, int light, int overlay) {
      if (!IrisCompat.isRenderShadow()) {
         if (isSelf || !transformType.firstPerson()) {
            long time = System.currentTimeMillis() - shootTimeStamp;
            if (time <= 50L) {
               renderIfNotSilenced(this.bedrockGunModel.getCurrentGunItem(), this.bedrockGunModel, poseStack, time, light, overlay, true);
            }
         }
      }
   }
}
