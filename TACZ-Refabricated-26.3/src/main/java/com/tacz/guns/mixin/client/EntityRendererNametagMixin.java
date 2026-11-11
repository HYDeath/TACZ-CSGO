package com.tacz.guns.mixin.client;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererNametagMixin<T extends Entity, S extends EntityRenderState> {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void tacz$hideCsgoNametags(T entity, S state, float partialTick, CallbackInfo ci) {
        if (!CsgoNametagHider.shouldHide(entity)) return;
        state.nameTag = null;
    }
}
