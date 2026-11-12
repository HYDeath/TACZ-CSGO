package com.tacz.guns.mixin.client;

import com.tacz.guns.api.client.other.RenderEntityHolder;
import com.tacz.guns.client.animation.third.InnerThirdPersonManager;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 对齐 1.20.1 Forge：setupAnim 末尾调用 InnerThirdPersonManager 调整手臂姿态。
 * 26.1.2 改为 setupAnim(HumanoidRenderState)，实体从 RenderEntityHolder 取。
 */
@Mixin(HumanoidModel.class)
public class HumanoidModelMixin<T extends HumanoidRenderState> {
    @Shadow
    @Final
    public ModelPart head;
    @Shadow
    @Final
    public ModelPart body;
    @Shadow
    @Final
    public ModelPart leftArm;
    @Shadow
    @Final
    public ModelPart rightArm;

    @Inject(method = "setupAnim", at = @At("TAIL"))
    private void tacz$thirdPersonGunPose(T state, CallbackInfo ci) {
        if (state.ageInTicks == 0) {
            return;
        }
        if (!(state instanceof RenderEntityHolder holder)) {
            return;
        }
        LivingEntity entity = holder.tacz$getEntity();
        if (entity == null) {
            return;
        }
        // walkAnimationSpeed 对应旧 limbSwingAmount
        float limbSwingAmount = state.walkAnimationSpeed;
        InnerThirdPersonManager.setRotationAnglesHead(entity, rightArm, leftArm, body, head, limbSwingAmount);
    }
}
