package cn.sh1rocu.tacz.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.renderer.item.drop.DropPose;
import com.tacz.guns.client.renderer.item.drop.DropView;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntityRenderer.class)
public abstract class ItemEntityRendererProxyMixin {
    @Shadow
    private ItemModelResolver itemModelResolver;

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V", at = @At("TAIL"))
    private void tacz$extractProxyRenderState(ItemEntity entity, ItemEntityRenderState state,
                                                float partialTick, CallbackInfo ci) {
        DropView shown = (DropView) state;
        DropPose pose = DropPose.of(entity);
        var renderStack = pose != null ? pose.stack() : ProxyGunRebuilder.tryRebuild(entity.getItem());
        if (renderStack != entity.getItem()) {
            state.extractItemGroupRenderState(entity, renderStack, itemModelResolver);
        }
        if (pose == null) {
            shown.tacz$dropView(null);
            return;
        }
        DropPose.View view = shown.tacz$dropView();
        if (view == null) shown.tacz$dropView(view = new DropPose.View());
        pose.view(entity, state.item, partialTick, view);
    }

    /** In a match a gun lies on its side where it fell; everywhere else it floats and turns as the game does it. */
    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", at = @At("HEAD"), cancellable = true)
    private void tacz$lying(ItemEntityRenderState state, PoseStack pose, SubmitNodeCollector collector,
                            CameraRenderState camera, CallbackInfo ci) {
        DropPose.View view = ((DropView) state).tacz$dropView();
        if (view == null || state.item.isEmpty()) return;
        state.shadowPieces.clear(); // a round spot below a long gun, and on stairs one a step away from it
        view.submit(state.item, pose, collector, state.lightCoords, state.outlineColor);
        ci.cancel();
    }
}
