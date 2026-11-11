package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.client.animation.statemachine.ItemAnimationStateContext;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.pojo.display.throwable.ThrowableDisplay;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.BedrockVersion;
import com.tacz.guns.compat.lrtactical.C4Variants;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

public final class ThrowableItemRenderer extends AnimateGeoItemRenderer<BedrockAnimatedModel, ItemAnimationStateContext> {
   private static final SlotModel SLOT_MODEL = new SlotModel();

   @Override
   public ItemAnimationStateContext initContext(ItemStack stack, Player player, float partialTick) {
      return new ItemAnimationStateContext();
   }

   @Override
   public void updateContext(ItemAnimationStateContext context, ItemStack stack, Player player, float partialTick) {
      context.setPartialTicks(partialTick);
   }

   private ThrowableDisplay display(ItemStack stack) {
      Identifier id = stack.getItem() instanceof ThrowableCompatItem item ? item.getThrowableId(stack) : null;
      if (id == null) {
         return null;
      }

      // C4-破坏 has no display of its own: it renders as C4.
      ThrowableDisplay display = ClientAssetsManager.INSTANCE.getThrowableDisplay(C4Variants.displayId(id));
      return display != null ? display : ClientAssetsManager.INSTANCE.getThrowableDisplay(Identifier.fromNamespaceAndPath("lrtactical", id.getPath()));
   }

   @Override
   public BedrockAnimatedModel getModel(ItemStack stack) {
      ThrowableDisplay display = this.display(stack);
      if (display != null && display.getModel() != null) {
         BedrockModelPOJO pojo = ClientAssetsManager.INSTANCE.getBedrockModelPOJO(display.getModel());
         if (pojo == null) {
            return null;
         }

         BedrockAnimatedModel model = pojo.getGeometryModelNew() != null
            ? new BedrockAnimatedModel(pojo, BedrockVersion.NEW)
            : new BedrockAnimatedModel(pojo, BedrockVersion.LEGACY);
         hideHandLocatorBones(model);
         return model;
      } else {
         return null;
      }
   }

   @Override
   public Identifier getTextureLocation(ItemStack stack) {
      ThrowableDisplay display = this.display(stack);
      return display == null ? null : display.getTexture();
   }

   @Override
   public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack, MultiBufferSource bufferSource, int light, int overlay) {
      if (!ctx.firstPerson()) {
         ThrowableDisplay display = this.display(stack);
         BedrockAnimatedModel model = this.getModel(stack);
         if (ctx != ItemDisplayContext.GUI && model != null && this.getTextureLocation(stack) != null) {
            poseStack.pushPose();
            poseStack.translate(0.5, 1.5, 0.5);
            poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
            model.render(poseStack, ctx, RenderTypes.entityCutout(this.getTextureLocation(stack)), light, overlay);
            poseStack.popPose();
         } else {
            Identifier slot = display != null && display.getSlotTexture() != null ? display.getSlotTexture() : MissingTextureAtlasSprite.getLocation();
            poseStack.pushPose();
            poseStack.translate(0.5, 1.5, 0.5);
            poseStack.mulPose(Axis.ZN.rotationDegrees(180.0F));
            VertexConsumer buffer = bufferSource.getBuffer(RenderTypes.entityTranslucent(slot));
            SLOT_MODEL.renderToBuffer(poseStack, buffer, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F);
            poseStack.popPose();
         }
      }
   }

   private static void hideHandLocatorBones(BedrockAnimatedModel model) {
      for (String node : new String[]{"righthand_pos", "lefthand_pos", "righthand", "lefthand"}) {
         BedrockPart bone = model.getNode(node);
         if (bone != null) {
            bone.visible = false;
         }
      }
   }
}
