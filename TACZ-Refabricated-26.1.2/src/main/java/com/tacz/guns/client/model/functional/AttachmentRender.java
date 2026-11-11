package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.model.BedrockAttachmentModel;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.IFunctionalSubmitter;
import com.tacz.guns.client.render.scope.ScopeRenderTypes;
import com.tacz.guns.client.renderer.item.AttachmentItemRenderer;
import com.tacz.guns.client.util.TaczClientDiagnostics;
import com.tacz.guns.util.RenderDistance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.lang3.tuple.Pair;

public class AttachmentRender implements IFunctionalSubmitter {
   private final BedrockGunModel bedrockGunModel;
   private final AttachmentType type;

   public AttachmentRender(BedrockGunModel bedrockGunModel, AttachmentType type) {
      this.bedrockGunModel = bedrockGunModel;
      this.type = type;
   }

   public static void submitAttachment(
      ItemStack attachmentItem, ItemStack gunItem, PoseStack poseStack, ItemDisplayContext transformType, SubmitNodeCollector collector, int light, int overlay
   ) {
      poseStack.translate(0.0, -1.5, 0.0);
      if (attachmentItem.getItem() instanceof IAttachment iAttachment) {
         Identifier attachmentId = iAttachment.getAttachmentId(attachmentItem);
         TimelessAPI.getClientAttachmentIndex(attachmentId).ifPresent(attachmentIndex -> {
            BedrockAttachmentModel model = attachmentIndex.getAttachmentModel();
            Identifier texture = attachmentIndex.getModelTexture();
            if (model != null && texture != null) {
               Pair<BedrockAttachmentModel, Identifier> lodModel = attachmentIndex.getLodModel();
               if (lodModel != null && !RenderDistance.inRenderHighPolyModelDistance(poseStack) && !transformType.firstPerson()) {
                  model = (BedrockAttachmentModel)lodModel.getLeft();
                  texture = (Identifier)lodModel.getRight();
               }

               RenderType renderType = RenderTypes.entityCutout(texture);
               renderType = ScopeRenderTypes.clipForViewmodel(renderType, texture, transformType != null && transformType.firstPerson());
               model.submit(attachmentItem, gunItem, poseStack, transformType, collector, renderType, texture, light, overlay);
            }
         });
      }
   }

   public static void renderAttachment(
      ItemStack attachmentItem, ItemStack gunItem, PoseStack poseStack, ItemDisplayContext transformType, int light, int overlay
   ) {
      poseStack.translate(0.0, -1.5, 0.0);
      if (attachmentItem.getItem() instanceof IAttachment iAttachment) {
         Identifier attachmentId = iAttachment.getAttachmentId(attachmentItem);
         TimelessAPI.getClientAttachmentIndex(attachmentId)
            .ifPresentOrElse(
               attachmentIndex -> {
                  BedrockAttachmentModel model = attachmentIndex.getAttachmentModel();
                  Identifier texture = attachmentIndex.getModelTexture();
                  if (model != null && texture != null) {
                     TaczClientDiagnostics.infoEvery(
                        "attachment-render",
                        attachmentId + ":ok",
                        1000L,
                        "render attachment={} gun={} ctx={} model={} texture={}",
                        attachmentId,
                        gunItem,
                        transformType,
                        model.getClass().getSimpleName(),
                        texture
                     );
                     Pair<BedrockAttachmentModel, Identifier> lodModel = attachmentIndex.getLodModel();
                     if (lodModel != null && !RenderDistance.inRenderHighPolyModelDistance(poseStack) && !transformType.firstPerson()) {
                        model = (BedrockAttachmentModel)lodModel.getLeft();
                        texture = (Identifier)lodModel.getRight();
                     }

                     RenderType renderType = RenderTypes.entityCutout(texture);
                     model.render(attachmentItem, gunItem, poseStack, transformType, renderType, light, overlay);
                  } else {
                     TaczClientDiagnostics.warnEvery(
                        "attachment-render",
                        attachmentId + ":asset-missing",
                        3000L,
                        "skip attachment={} model={} texture={}",
                        attachmentId,
                        model != null,
                        texture
                     );
                     renderMissingAttachment(poseStack, light, overlay);
                  }
               },
               () -> {
                  TaczClientDiagnostics.warnEvery(
                     "attachment-render", attachmentId + ":index-missing", 3000L, "missing client attachment index for {}", attachmentId
                  );
                  renderMissingAttachment(poseStack, light, overlay);
               }
            );
      } else {
         TaczClientDiagnostics.warnEvery(
            "attachment-render",
            attachmentItem.getItem() + ":not-attachment",
            3000L,
            "skip non-attachment item={} stack={}",
            attachmentItem.getItem(),
            attachmentItem
         );
      }
   }

   private static void renderMissingAttachment(PoseStack poseStack, int light, int overlay) {
      MultiBufferSource bufferSource = Minecraft.getInstance().renderBuffers().bufferSource();
      VertexConsumer buffer = bufferSource.getBuffer(RenderTypes.entityTranslucent(MissingTextureAtlasSprite.getLocation()));
      AttachmentItemRenderer.SLOT_ATTACHMENT_MODEL.renderToBuffer(poseStack, buffer, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F);
   }

   @Override
   public void extract(IFunctionalSubmitter.ExtractionContext context) {
      ItemStack attachmentItem = this.bedrockGunModel.getCurrentAttachmentItem().get(this.type);
      if (attachmentItem != null && !attachmentItem.isEmpty()) {
         ItemStack frozenAttachment = attachmentItem.copy();
         ItemStack frozenGun = this.bedrockGunModel.getCurrentGunItem().copy();
         PoseStack frozenPose = context.poseStack();
         ItemDisplayContext displayContext = context.displayContext();
         int light = context.light();
         int overlay = context.overlay();
         context.add(collector -> {
            PoseStack taskPose = new PoseStack();
            taskPose.last().pose().set(frozenPose.last().pose());
            taskPose.last().normal().set(frozenPose.last().normal());
            submitAttachment(frozenAttachment, frozenGun, taskPose, displayContext, collector, light, overlay);
         });
      }
   }

   @Override
   public void render(PoseStack poseStack, VertexConsumer vertexBuffer, ItemDisplayContext transformType, int light, int overlay) {
   }
}
