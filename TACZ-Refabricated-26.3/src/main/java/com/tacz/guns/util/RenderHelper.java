package com.tacz.guns.util;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.compat.ar.ARCompat;
import com.tacz.guns.compat.ysm.YsmHandCompat;
import com.tacz.guns.config.client.RenderConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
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

    public static void renderFirstPersonArm(LocalPlayer player, HumanoidArm hand, PoseStack matrixStack,
                                            SubmitNodeCollector collector, int combinedLight) {
        if (player == null || collector == null) {
            return;
        }
        EntityRenderer<?, ?> entityRenderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if (!(entityRenderer instanceof AvatarRenderer<?> avatarRenderer)) {
            return;
        }

        if (ARCompat.shouldAccelerate()) {
            ARCompat.setRenderingLevel();
        }

        net.minecraft.resources.Identifier skinTexture = player.getSkin().body().texturePath();
        boolean forceVanillaArms = RenderConfig.FORCE_VANILLA_FIRST_PERSON_ARMS != null
                && RenderConfig.FORCE_VANILLA_FIRST_PERSON_ARMS.get();
        if (forceVanillaArms || !YsmHandCompat.tryRenderArm(player, hand, matrixStack, collector, combinedLight)) {
            submitVanillaArm(avatarRenderer, player, hand, matrixStack, collector, combinedLight, skinTexture);
        }

        if (ARCompat.shouldAccelerate()) {
            ARCompat.resetRenderingLevel();
        }
    }

    private static void submitVanillaArm(AvatarRenderer<?> avatarRenderer, LocalPlayer player, HumanoidArm hand,
                                         PoseStack matrixStack, SubmitNodeCollector collector, int combinedLight,
                                         net.minecraft.resources.Identifier skinTexture) {
        net.minecraft.client.model.player.PlayerModel model = avatarRenderer.getModel();
        net.minecraft.client.model.geom.ModelPart arm = hand == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        arm.resetPose();
        arm.visible = true;
        boolean sleeveVisible = player.isModelPartShown(hand == HumanoidArm.RIGHT
                ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        model.leftSleeve.visible = sleeveVisible;
        model.rightSleeve.visible = sleeveVisible;
        model.leftArm.zRot = -0.1f;
        model.rightArm.zRot = 0.1f;
        collector.submitModelPart(arm, matrixStack,
                net.minecraft.client.renderer.rendertype.RenderTypes.entityTranslucent(skinTexture),
                combinedLight, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, null);
        net.minecraft.client.model.geom.ModelPart sleeve = hand == HumanoidArm.RIGHT ? model.rightSleeve : model.leftSleeve;
        if (sleeveVisible) {
            sleeve.resetPose();
            sleeve.visible = true;
            sleeve.zRot = hand == HumanoidArm.RIGHT ? 0.1f : -0.1f;
            collector.submitModelPart(sleeve, matrixStack,
                    net.minecraft.client.renderer.rendertype.RenderTypes.entityTranslucent(skinTexture),
                    combinedLight, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, null);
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
