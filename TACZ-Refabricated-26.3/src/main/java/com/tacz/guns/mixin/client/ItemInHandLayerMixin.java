package com.tacz.guns.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.client.other.LocalPlayerFlagged;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.model.functional.MuzzleFlashRender;
import com.tacz.guns.client.model.functional.ShellRender;
import com.tacz.guns.client.renderer.item.GunItemRendererWrapper;
import com.tacz.guns.client.renderer.other.HumanoidOffhandRender;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.1.2 中 ItemInHandLayer.render(...) 已被 submit(...)/submitArmWithItem(...) 取代，
 * 不再携带 LivingEntity 参数，只提供 ArmedEntityRenderState。
 * “是否本地玩家第一人称视角”通过 ArmedEntityRenderStateMixin 在 extractArmedEntityRenderState
 * 阶段打的标记（LocalPlayerFlagged）读取；实体引用由 RenderEntityHolder 保存，
 * 供第三人称副手与快捷栏枪械提交使用。
 */
@Mixin(ItemInHandLayer.class)
public class ItemInHandLayerMixin {
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;FF)V", at = @At(value = "TAIL"))
    private void tacz$submitTail(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int packedLight, ArmedEntityRenderState renderState, float limbSwing, float limbSwingAmount, CallbackInfo ci) {
        MuzzleFlashRender.isSelf = false;
        ShellRender.isSelf = false;
        HumanoidOffhandRender.renderGun(renderState, poseStack, submitNodeCollector, packedLight);
    }

    @Inject(method = "submitArmWithItem(Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V", at = @At(value = "HEAD"), cancellable = true)
    private void tacz$submitArmWithItemHead(ArmedEntityRenderState renderState, ItemStackRenderState itemStackRenderState, ItemStack itemStack, HumanoidArm arm, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int packedLight, CallbackInfo ci) {
        if (((LocalPlayerFlagged) renderState).tacz$isLocalPlayer()) {
            MuzzleFlashRender.isSelf = true;
            ShellRender.isSelf = true;
        }
        ItemStack mainHand = renderState.getMainHandItemStack();
        if (IGun.getIGunOrNull(mainHand) != null && arm != renderState.mainArm) {
            GunItemRendererWrapper.IS_MAIN_HAND_SUBMIT = false;
            ci.cancel();
            return;
        }
        GunItemRendererWrapper.IS_MAIN_HAND_SUBMIT = arm == renderState.mainArm;
    }

    @Inject(method = "submitArmWithItem(Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V", at = @At(value = "TAIL"))
    private void tacz$submitArmWithItemTail(ArmedEntityRenderState renderState, ItemStackRenderState itemStackRenderState, ItemStack itemStack, HumanoidArm arm, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int packedLight, CallbackInfo ci) {
        MuzzleFlashRender.isSelf = false;
        ShellRender.isSelf = false;
        GunItemRendererWrapper.IS_MAIN_HAND_SUBMIT = false;
    }
}
