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
    public void extract(ExtractionContext context) {
        if (!context.displayContext().firstPerson() || !bedrockGunModel.getRenderHand()
                || Minecraft.getInstance().player == null) {
            return;
        }
        PoseStack frozenPose = context.poseStack();
        frozenPose.rotate(Axis.ZP.rotationDegrees(180f));
        int light = context.light();
        context.add(collector -> RenderHelper.renderFirstPersonArm(
                Minecraft.getInstance().player, HumanoidArm.RIGHT, frozenPose, collector, light));
    }

    @Override
    public void render(PoseStack poseStack, VertexConsumer vertexBuffer, ItemDisplayContext transformType, int light, int overlay) {
        if (transformType.firstPerson()) {
            if (!bedrockGunModel.getRenderHand()) {
                return;
            }
            poseStack.rotate(Axis.ZP.rotationDegrees(180f));
            Matrix3f normal = new Matrix3f(poseStack.last().normal());
            Matrix4f pose = new Matrix4f(poseStack.last().pose());
            //和枪械模型共用顶点缓冲的都需要代理到渲染结束后渲染
            bedrockGunModel.delegateRender((poseStack1, vertexBuffer1, transformType1, light1, overlay1) -> {
                PoseStack poseStack2 = new PoseStack();
                poseStack2.last().normal().mul(normal);
                poseStack2.last().pose().mul(pose);
                // endBatch 收口到 FirstPersonRenderEvent 最外层统一调用，避免打断后续 delegate 渲染器(枪口火光/抛壳等)的批次
                RenderHelper.renderFirstPersonArm(Minecraft.getInstance().player, HumanoidArm.RIGHT, poseStack2, light1);
            });
        }
    }
}
