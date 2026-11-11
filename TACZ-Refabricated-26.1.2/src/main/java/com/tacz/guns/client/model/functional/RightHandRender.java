package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.IFunctionalSubmitter;
import com.tacz.guns.util.RenderHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class RightHandRender implements IFunctionalSubmitter {
   private final BedrockAnimatedModel bedrockGunModel;

   public RightHandRender(BedrockAnimatedModel bedrockGunModel) {
      this.bedrockGunModel = bedrockGunModel;
   }

   @Override
   public void extract(IFunctionalSubmitter.ExtractionContext context) {
      if (context.displayContext().firstPerson() && this.bedrockGunModel.getRenderHand() && Minecraft.getInstance().player != null) {
         PoseStack frozenPose = context.poseStack();
         frozenPose.mulPose(Axis.ZP.rotationDegrees(180.0F));
         int light = context.light();
         context.add(collector -> RenderHelper.renderFirstPersonArm(Minecraft.getInstance().player, HumanoidArm.RIGHT, frozenPose, collector, light));
      }
   }

   @Override
   public void render(PoseStack poseStack, VertexConsumer vertexBuffer, ItemDisplayContext transformType, int light, int overlay) {
      if (transformType.firstPerson()) {
         if (!this.bedrockGunModel.getRenderHand()) {
            return;
         }

         poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
         Matrix3f normal = new Matrix3f(poseStack.last().normal());
         Matrix4f pose = new Matrix4f(poseStack.last().pose());
         this.bedrockGunModel.delegateRender((poseStack1, vertexBuffer1, transformType1, light1, overlay1) -> {
            PoseStack poseStack2 = new PoseStack();
            poseStack2.last().normal().mul(normal);
            poseStack2.last().pose().mul(pose);
            RenderHelper.renderFirstPersonArm(Minecraft.getInstance().player, HumanoidArm.RIGHT, poseStack2, light1);
         });
      }
   }
}
