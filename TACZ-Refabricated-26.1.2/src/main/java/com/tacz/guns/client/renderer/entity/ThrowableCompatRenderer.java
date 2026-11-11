package com.tacz.guns.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.renderer.item.ThrowableItemRenderer;
import com.tacz.guns.entity.ThrowableCompatEntity;
import com.tacz.guns.init.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class ThrowableCompatRenderer extends EntityRenderer<ThrowableCompatEntity, ThrowableCompatRenderer.State> {
   private final ThrowableItemRenderer modelRenderer = new ThrowableItemRenderer();

   public ThrowableCompatRenderer(Context context) {
      super(context);
   }

   public ThrowableCompatRenderer.State createRenderState() {
      return new ThrowableCompatRenderer.State();
   }

   public void extractRenderState(ThrowableCompatEntity entity, ThrowableCompatRenderer.State state, float partialTick) {
      super.extractRenderState(entity, state, partialTick);
      state.throwableId = entity.getThrowableId();
      state.level = entity.level();
      state.position = entity.getPosition(partialTick);
      state.yRot = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
      state.xRot = Mth.rotLerp(partialTick, entity.xRotO, entity.getXRot());
      state.spin = entity.tickCount + partialTick;
   }

   public void submit(ThrowableCompatRenderer.State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState cameraState) {
      if (state.throwableId != null && state.level != null) {
         ItemStack stack = ModItems.LRTACTICAL_THROWABLE.createStack(state.throwableId);
         BedrockAnimatedModel model = this.modelRenderer.getModel(stack);
         Identifier texture = this.modelRenderer.getTextureLocation(stack);
         if (model != null && texture != null) {
            poseStack.pushPose();

            try {
               poseStack.mulPose(Axis.YP.rotationDegrees(state.yRot));
               poseStack.mulPose(Axis.XP.rotationDegrees(state.xRot));
               poseStack.mulPose(Axis.ZP.rotationDegrees(state.spin * 18.0F));
               poseStack.translate(0.0F, 1.5F, 0.0F);
               poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
               BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
               model.render(poseStack, ItemDisplayContext.GROUND, RenderTypes.entityCutout(texture), state.lightCoords, OverlayTexture.NO_OVERLAY);
               buffers.endBatch();
            } finally {
               model.cleanAnimationTransform();
               poseStack.popPose();
            }
         }
      }
   }

   public static final class State extends EntityRenderState {
      public Identifier throwableId;
      public Level level;
      public Vec3 position = Vec3.ZERO;
      public float yRot;
      public float xRot;
      public float spin;
   }
}
