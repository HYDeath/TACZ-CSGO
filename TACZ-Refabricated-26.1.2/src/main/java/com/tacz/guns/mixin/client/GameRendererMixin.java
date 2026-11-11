package com.tacz.guns.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.client.event.RenderItemInHandBobEvent;
import com.tacz.guns.api.client.event.RenderLevelBobEvent;
import com.tacz.guns.client.renderer.other.GunHurtBobTweak;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
   @Unique
   private int tacz$itemInHandRenderDepth;

   @Inject(method = "renderItemInHand", at = @At("HEAD"))
   private void tacz$markItemInHandContext(CameraRenderState cameraRenderState, float partialTick, Matrix4fc matrix4fc, CallbackInfo ci) {
      this.tacz$itemInHandRenderDepth++;
   }

   @Inject(method = "renderItemInHand", at = @At("RETURN"))
   private void tacz$clearItemInHandContext(CameraRenderState cameraRenderState, float partialTick, Matrix4fc matrix4fc, CallbackInfo ci) {
      this.tacz$itemInHandRenderDepth = Math.max(0, this.tacz$itemInHandRenderDepth - 1);
   }

   @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
   public void onBobHurt(CameraRenderState cameraRenderState, PoseStack pMatrixStack, CallbackInfo ci) {
      if (cameraRenderState.entityRenderState.isPlayer
         && !cameraRenderState.entityRenderState.isDeadOrDying
         && GunHurtBobTweak.onHurtBobTweak(cameraRenderState.entityRenderState, pMatrixStack)) {
         ci.cancel();
      } else {
         boolean cancel;
         if (this.tacz$itemInHandRenderDepth > 0) {
            RenderItemInHandBobEvent.BobHurt event = new RenderItemInHandBobEvent.BobHurt();
            ((RenderItemInHandBobEvent.HurtCallback)RenderItemInHandBobEvent.HURT.invoker()).post(event);
            cancel = event.isCanceled();
         } else {
            RenderLevelBobEvent.BobHurt event = new RenderLevelBobEvent.BobHurt();
            ((RenderLevelBobEvent.HurtCallback)RenderLevelBobEvent.HURT.invoker()).post(event);
            cancel = event.isCanceled();
         }

         if (cancel) {
            ci.cancel();
         }
      }
   }

   @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
   public void onBobView(CameraRenderState cameraRenderState, PoseStack pMatrixStack, CallbackInfo ci) {
      boolean cancel;
      if (this.tacz$itemInHandRenderDepth > 0) {
         RenderItemInHandBobEvent.BobView event = new RenderItemInHandBobEvent.BobView();
         ((RenderItemInHandBobEvent.ViewCallback)RenderItemInHandBobEvent.VIEW.invoker()).post(event);
         cancel = event.isCanceled();
      } else {
         RenderLevelBobEvent.BobView event = new RenderLevelBobEvent.BobView();
         ((RenderLevelBobEvent.ViewCallback)RenderLevelBobEvent.VIEW.invoker()).post(event);
         cancel = event.isCanceled();
      }

      if (cancel) {
         ci.cancel();
      }
   }
}
