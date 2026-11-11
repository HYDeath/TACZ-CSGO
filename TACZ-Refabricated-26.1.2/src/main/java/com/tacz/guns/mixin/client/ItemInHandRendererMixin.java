package com.tacz.guns.mixin.client;

import cn.sh1rocu.tacz.client.renderer.BuiltinItemRendererRegistry;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import com.tacz.guns.api.client.other.KeepingItemRenderer;
import com.tacz.guns.client.event.FirstPersonRenderContext;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import com.tacz.guns.compat.firstperson.FirstPersonAnimationCompat;
import com.tacz.guns.compat.iris.IrisCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public class ItemInHandRendererMixin implements KeepingItemRenderer {
   @Shadow
   private float mainHandHeight;
   @Shadow
   private float oMainHandHeight;
   @Shadow
   private ItemStack mainHandItem;
   @Unique
   private ItemStack tacz$KeepItem;
   @Unique
   private long tacz$KeepTimeMs;
   @Unique
   private long tacz$KeepTimestamp;

   @Inject(method = "renderHandsWithItems", at = @At("HEAD"))
   public void beforeHandRender(
      float pPartialTicks, PoseStack pMatrixStack, SubmitNodeCollector pBuffer, LocalPlayer pPlayerEntity, int pCombinedLight, CallbackInfo ci
   ) {
      ((BeforeRenderHandEvent.Callback)BeforeRenderHandEvent.CALLBACK.invoker()).post(new BeforeRenderHandEvent(pMatrixStack));
   }

   @WrapOperation(
      method = "renderHandsWithItems",
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderArmWithItem(Lnet/minecraft/client/player/AbstractClientPlayer;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V"
      )
   )
   private void tacz$submitArmWithAnimatedItem(
      ItemInHandRenderer instance,
      AbstractClientPlayer player,
      float frameInterp,
      float xRot,
      InteractionHand hand,
      float attack,
      ItemStack itemStack,
      float inverseArmHeight,
      PoseStack poseStack,
      SubmitNodeCollector collector,
      int lightCoords,
      Operation<Void> original
   ) {
      if (player instanceof LocalPlayer localPlayer && Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
         ItemStack mainRenderStack = FirstPersonAnimationCompat.getMainRenderStack(localPlayer);
         if (hand != InteractionHand.OFF_HAND || !FirstPersonAnimationCompat.isTaczViewmodel(mainRenderStack)) {
            ItemStack renderStack = hand == InteractionHand.MAIN_HAND ? mainRenderStack : itemStack;
            if (!(
               BuiltinItemRendererRegistry.INSTANCE.get(renderStack.getItem()) instanceof AnimateGeoItemRenderer<?, ?> geoRenderer
                  && geoRenderer.getModel(renderStack) != null
            )) {
               original.call(new Object[]{instance, player, frameInterp, xRot, hand, attack, itemStack, inverseArmHeight, poseStack, collector, lightCoords});
            } else if (IrisCompat.shouldRenderInCurrentHandPhase(renderStack)) {
               ItemDisplayContext context = player.getMainArm() == HumanoidArm.RIGHT
                  ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                  : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
               if (geoRenderer.needReInit(renderStack)) {
                  geoRenderer.tryInit(renderStack, localPlayer, frameInterp);
               }

               poseStack.pushPose();

               try {
                  FirstPersonRenderContext.runWithCollector(
                     collector, () -> geoRenderer.renderFirstPerson(localPlayer, renderStack, context, poseStack, collector, lightCoords, frameInterp)
                  );
               } finally {
                  poseStack.popPose();
               }
            }
         }
      } else {
         original.call(new Object[]{instance, player, frameInterp, xRot, hand, attack, itemStack, inverseArmHeight, poseStack, collector, lightCoords});
      }
   }

   @Inject(method = "tick", at = @At("HEAD"))
   public void cancelEquippedProgress(CallbackInfo ci) {
   }

   @Unique
   @Override
   public void keep(ItemStack itemStack, long timeMs) {
      long time = System.currentTimeMillis() - this.tacz$KeepTimestamp;
      if (time >= this.tacz$KeepTimeMs) {
         this.tacz$KeepTimeMs = timeMs;
         this.tacz$KeepTimestamp = System.currentTimeMillis();
         this.tacz$KeepItem = itemStack;
         this.mainHandItem = itemStack;
      }
   }

   @Override
   public ItemStack getCurrentItem() {
      if (Minecraft.getInstance().player == null) {
         return this.mainHandItem;
      }

      if (this.tacz$KeepItem != null) {
         long time = System.currentTimeMillis() - this.tacz$KeepTimestamp;
         if (time < this.tacz$KeepTimeMs) {
            return this.tacz$KeepItem;
         }

         this.tacz$KeepItem = null;
      }

      return this.mainHandItem;
   }
}
