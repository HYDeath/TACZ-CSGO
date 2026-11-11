package com.tacz.guns.client.renderer.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.block.TargetBlock;
import com.tacz.guns.block.entity.StatueBlockEntity;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.config.client.RenderConfig;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider.Context;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Util;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public class StatueRenderer implements BlockEntityRenderer<StatueBlockEntity, StatueRenderer.State> {
   private final ItemModelResolver itemModelResolver;

   public StatueRenderer(Context context) {
      this.itemModelResolver = context.itemModelResolver();
   }

   public static Optional<BedrockModel> getModel() {
      return InternalAssetLoader.getBedrockModel(InternalAssetLoader.STATUE_MODEL_LOCATION);
   }

   public StatueRenderer.State createRenderState() {
      return new StatueRenderer.State();
   }

   public void extractRenderState(
      StatueBlockEntity blockEntity, StatueRenderer.State state, float partialTick, Vec3 cameraPos, CrumblingOverlay crumblingOverlay
   ) {
      BlockEntityRenderState.extractBase(blockEntity, state, crumblingOverlay);
      state.blockEntity = blockEntity;
   }

   public void submit(StatueRenderer.State state, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, CameraRenderState cameraRenderState) {
      StatueBlockEntity blockEntity = state.blockEntity;
      if (blockEntity != null) {
         int combinedLightIn = state.lightCoords;
         getModel()
            .ifPresent(
               model -> {
                  final Level level = blockEntity.getLevel();
                  if (level != null) {
                     BufferSource bufferIn = Minecraft.getInstance().renderBuffers().bufferSource();
                     poseStack.pushPose();
                     BlockState blockState = blockEntity.getBlockState();
                     Direction facing = (Direction)blockState.getValue(TargetBlock.FACING);
                     poseStack.translate(0.5, 1.5, 0.5);
                     poseStack.mulPose(Axis.YN.rotationDegrees((facing.get2DDataValue() + 2) % 4 * 90));
                     poseStack.mulPose(Axis.ZN.rotationDegrees(180.0F));
                     RenderType renderType = RenderConfig.BLOCK_ENTITY_TRANSLUCENT.get()
                        ? RenderTypes.entityTranslucent(getTextureLocation(), true)
                        : RenderTypes.entityCutout(getTextureLocation(), true);
                     model.render(poseStack, ItemDisplayContext.NONE, renderType, combinedLightIn, OverlayTexture.NO_OVERLAY);
                     poseStack.scale(0.5F, 0.5F, 0.5F);
                     poseStack.translate(0.0, -0.875, -1.2);
                     poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
                     double offset = Math.sin(Util.getMillis() / 500.0) * 0.1;
                     poseStack.translate(0.0, offset, 0.0);
                     ItemStack stack = blockEntity.getGunItem();
                     ItemStackRenderState itemStackRenderState = new ItemStackRenderState();
                     ItemOwner itemOwner = new ItemOwner() {
                        public Level level() {
                           return level;
                        }

                        public Vec3 position() {
                           return Vec3.atCenterOf(blockEntity.getBlockPos());
                        }

                        public float getVisualRotationYInDegrees() {
                           return 0.0F;
                        }
                     };
                     this.itemModelResolver.updateForTopItem(itemStackRenderState, stack, ItemDisplayContext.FIXED, level, itemOwner, 0);
                     itemStackRenderState.submit(poseStack, submitNodeCollector, LightCoordsUtil.pack(15, 15), OverlayTexture.NO_OVERLAY, -1);
                     poseStack.popPose();
                     bufferIn.endBatch();
                  }
               }
            );
      }
   }

   public static Identifier getTextureLocation() {
      return InternalAssetLoader.STATUE_TEXTURE_LOCATION;
   }

   public int getViewDistance() {
      return RenderConfig.TARGET_RENDER_DISTANCE.get();
   }

   public boolean shouldRenderOffScreen() {
      return true;
   }

   public boolean shouldRender(StatueBlockEntity pBlockEntity, Vec3 pCameraPos) {
      return Vec3.atCenterOf(pBlockEntity.getBlockPos().above()).closerThan(pCameraPos, this.getViewDistance());
   }

   public static class State extends BlockEntityRenderState {
      public StatueBlockEntity blockEntity;
   }
}
