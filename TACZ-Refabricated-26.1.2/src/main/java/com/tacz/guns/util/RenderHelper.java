package com.tacz.guns.util;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.compat.ar.ARCompat;
import com.tacz.guns.compat.ysm.YsmHandCompat;
import com.tacz.guns.config.client.RenderConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.jetbrains.annotations.Nullable;

@Environment(EnvType.CLIENT)
public final class RenderHelper {
   @Nullable
   private static SubmitNodeCollector currentHandSubmitNodeCollector;

   public static void setCurrentHandSubmitNodeCollector(@Nullable SubmitNodeCollector collector) {
      currentHandSubmitNodeCollector = collector;
   }

   @Nullable
   public static SubmitNodeCollector getCurrentHandSubmitNodeCollector() {
      return currentHandSubmitNodeCollector;
   }

   public static boolean hasCurrentSubmitNodeCollector() {
      return currentHandSubmitNodeCollector != null;
   }

   public static void renderFirstPersonArm(LocalPlayer player, HumanoidArm hand, PoseStack matrixStack, SubmitNodeCollector collector, int combinedLight) {
      if (player != null && collector != null) {
         if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof AvatarRenderer<?> avatarRenderer) {
            if (ARCompat.shouldAccelerate()) {
               ARCompat.setRenderingLevel();
            }

            Identifier skinTexture = player.getSkin().body().texturePath();
            boolean forceVanillaArms = RenderConfig.FORCE_VANILLA_FIRST_PERSON_ARMS != null && RenderConfig.FORCE_VANILLA_FIRST_PERSON_ARMS.get();
            if (forceVanillaArms || !YsmHandCompat.tryRenderArm(player, hand, matrixStack, collector, combinedLight)) {
               submitVanillaArm(avatarRenderer, player, hand, matrixStack, collector, combinedLight, skinTexture);
            }

            if (ARCompat.shouldAccelerate()) {
               ARCompat.resetRenderingLevel();
            }
         }
      }
   }

   private static void submitVanillaArm(
      AvatarRenderer<?> avatarRenderer,
      LocalPlayer player,
      HumanoidArm hand,
      PoseStack matrixStack,
      SubmitNodeCollector collector,
      int combinedLight,
      Identifier skinTexture
   ) {
      PlayerModel model = (PlayerModel)avatarRenderer.getModel();
      ModelPart arm = hand == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
      arm.resetPose();
      arm.visible = true;
      boolean sleeveVisible = player.isModelPartShown(hand == HumanoidArm.RIGHT ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
      model.leftSleeve.visible = sleeveVisible;
      model.rightSleeve.visible = sleeveVisible;
      model.leftArm.zRot = -0.1F;
      model.rightArm.zRot = 0.1F;
      collector.submitModelPart(arm, matrixStack, RenderTypes.entityTranslucent(skinTexture), combinedLight, OverlayTexture.NO_OVERLAY, null);
      ModelPart sleeve = hand == HumanoidArm.RIGHT ? model.rightSleeve : model.leftSleeve;
      if (sleeveVisible) {
         sleeve.resetPose();
         sleeve.visible = true;
         sleeve.zRot = hand == HumanoidArm.RIGHT ? 0.1F : -0.1F;
         collector.submitModelPart(sleeve, matrixStack, RenderTypes.entityTranslucent(skinTexture), combinedLight, OverlayTexture.NO_OVERLAY, null);
      }
   }

   @Deprecated
   public static void renderFirstPersonArm(LocalPlayer player, HumanoidArm hand, PoseStack matrixStack, int combinedLight) {
      SubmitNodeCollector collector = currentHandSubmitNodeCollector;
      if (collector != null) {
         renderFirstPersonArm(player, hand, matrixStack, collector, combinedLight);
      }
   }
}
