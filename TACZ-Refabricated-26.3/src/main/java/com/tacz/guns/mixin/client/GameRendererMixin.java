package com.tacz.guns.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.client.event.RenderItemInHandBobEvent;
import com.tacz.guns.api.client.event.RenderLevelBobEvent;
import com.tacz.guns.client.renderer.other.GunHurtBobTweak;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Unique
    private int tacz$itemInHandRenderDepth;

    /**
     * 26.1.2 中 getFov 已从 GameRenderer 移除（迁移到 Camera），无法再用它来区分
     * 当前是渲染 Level 还是渲染 HandWithItem。bobHurt/bobView 现在只在
     * renderItemInHand 与 renderLevel 这两个方法中被调用，因此改为直接在这两个方法上标记上下文。
     */
    @Inject(method = "renderItemInHand", at = @At("HEAD"))
    private void tacz$markItemInHandContext(CameraRenderState cameraRenderState, PlayerRenderState playerRenderState, GpuTextureView lightmap, CallbackInfo ci) {
        this.tacz$itemInHandRenderDepth++;
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void tacz$clearItemInHandContext(CameraRenderState cameraRenderState, PlayerRenderState playerRenderState, GpuTextureView lightmap, CallbackInfo ci) {
        this.tacz$itemInHandRenderDepth = Math.max(0, this.tacz$itemInHandRenderDepth - 1);
    }

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    public void onBobHurt(CameraRenderState cameraRenderState, PoseStack pMatrixStack, CallbackInfo ci) {
        // 取消受伤导致的视角摇晃
        if (cameraRenderState.entityRenderState.isPlayer && !cameraRenderState.entityRenderState.isDeadOrDying) {
            if (GunHurtBobTweak.onHurtBobTweak(cameraRenderState.entityRenderState, pMatrixStack)) {
                ci.cancel();
                return;
            }
        }
        // 触发其他事件
        boolean cancel;
        if (tacz$itemInHandRenderDepth > 0) {
            var event = new RenderItemInHandBobEvent.BobHurt();
            RenderItemInHandBobEvent.HURT.invoker().post(event);
            cancel = event.isCanceled();
        } else {
            var event = new RenderLevelBobEvent.BobHurt();
            RenderLevelBobEvent.HURT.invoker().post(event);
            cancel = event.isCanceled();
        }
        if (cancel) {
            ci.cancel();
        }
    }

    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    public void onBobView(CameraRenderState cameraRenderState, PoseStack pMatrixStack, CallbackInfo ci) {
        boolean cancel;
        if (tacz$itemInHandRenderDepth > 0) {
            var event = new RenderItemInHandBobEvent.BobView();
            RenderItemInHandBobEvent.VIEW.invoker().post(event);
            cancel = event.isCanceled();
        } else {
            var event = new RenderLevelBobEvent.BobView();
            RenderLevelBobEvent.VIEW.invoker().post(event);
            cancel = event.isCanceled();
        }
        if (cancel) {
            ci.cancel();
        }
    }
}
