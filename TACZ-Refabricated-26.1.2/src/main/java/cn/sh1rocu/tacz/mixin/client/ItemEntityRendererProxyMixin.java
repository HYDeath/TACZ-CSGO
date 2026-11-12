package cn.sh1rocu.tacz.mixin.client;

import com.tacz.guns.client.util.ProxyGunRebuilder;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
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
        var renderStack = ProxyGunRebuilder.tryRebuild(entity.getItem());
        if (renderStack != entity.getItem()) {
            state.extractItemGroupRenderState(entity, renderStack, itemModelResolver);
        }
    }
}
