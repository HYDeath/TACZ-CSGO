package com.tacz.guns.client.renderer.entity;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.entity.TargetMinecart;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.entity.AbstractMinecartRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider.Context;
import net.minecraft.client.renderer.entity.state.MinecartRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemDisplayContext;

@Environment(EnvType.CLIENT)
public class TargetMinecartRenderer extends AbstractMinecartRenderer<TargetMinecart, TargetMinecartRenderer.State> {
   private static final String HEAD_NAME = "head";
   private static final String HEAD_2_NAME = "head2";
   private static final Map<UUID, Identifier> SKIN_CACHE = new ConcurrentHashMap<>();

   public TargetMinecartRenderer(Context ctx) {
      super(ctx, ModelLayers.TNT_MINECART);
      this.shadowRadius = 0.25F;
   }

   public static Optional<BedrockModel> getModel() {
      return InternalAssetLoader.getBedrockModel(InternalAssetLoader.TARGET_MINECART_MODEL_LOCATION);
   }

   private static Identifier resolveSkin(GameProfile gameProfile) {
      UUID id = gameProfile.id();
      Identifier cached = SKIN_CACHE.get(id);
      if (cached != null) {
         return cached;
      }

      Minecraft.getInstance().getSkinManager().get(gameProfile).thenAccept(opt -> opt.ifPresent(skin -> SKIN_CACHE.put(id, skin.body().texturePath())));
      PlayerSkin defaultSkin = DefaultPlayerSkin.get(gameProfile);
      return defaultSkin.body().texturePath();
   }

   public TargetMinecartRenderer.State createRenderState() {
      return new TargetMinecartRenderer.State();
   }

   public void extractRenderState(TargetMinecart minecart, TargetMinecartRenderer.State state, float partialTicks) {
      super.extractRenderState(minecart, state, partialTicks);
      state.gameProfile = minecart.getGameProfile();
   }

   protected void submitMinecartContents(
      TargetMinecartRenderer.State state,
      BlockModelRenderState blockModelRenderState,
      PoseStack stack,
      SubmitNodeCollector submitNodeCollector,
      int packedLight
   ) {
      getModel().ifPresent(model -> {
         BedrockPart headModel = model.getNode("head");
         BedrockPart head2Model = model.getNode("head2");
         headModel.visible = false;
         head2Model.visible = false;
         BufferSource buffer = Minecraft.getInstance().renderBuffers().bufferSource();
         stack.pushPose();
         stack.translate(0.5, 1.875, 0.5);
         stack.scale(1.5F, 1.5F, 1.5F);
         stack.mulPose(Axis.ZN.rotationDegrees(180.0F));
         stack.mulPose(Axis.YN.rotationDegrees(90.0F));
         RenderType renderType = RenderTypes.entityTranslucent(InternalAssetLoader.TARGET_MINECART_TEXTURE_LOCATION, true);
         model.render(stack, ItemDisplayContext.NONE, renderType, packedLight, OverlayTexture.NO_OVERLAY);
         GameProfile gameProfile = state.gameProfile;
         if (gameProfile != null) {
            stack.translate(0.0, 1.0, -0.28125);
            Identifier skin = resolveSkin(gameProfile);
            headModel.visible = true;
            RenderType skullRenderType = RenderTypes.entityTranslucent(skin, true);
            headModel.render(stack, ItemDisplayContext.NONE, buffer.getBuffer(skullRenderType), packedLight, OverlayTexture.NO_OVERLAY);
            head2Model.visible = true;
            stack.translate(0.0, 0.0, 0.01);
            head2Model.render(stack, ItemDisplayContext.NONE, buffer.getBuffer(skullRenderType), packedLight, OverlayTexture.NO_OVERLAY);
         }

         stack.popPose();
         buffer.endBatch();
      });
   }

   public static class State extends MinecartRenderState {
      public GameProfile gameProfile;
   }
}
