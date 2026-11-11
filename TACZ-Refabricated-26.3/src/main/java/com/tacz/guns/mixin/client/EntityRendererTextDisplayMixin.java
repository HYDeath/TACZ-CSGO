package com.tacz.guns.mixin.client;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererTextDisplayMixin<T extends Entity, S extends EntityRenderState> {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void tacz$hideCnPassengerNameplates(T entity, Frustum frustum, double camX, double camY, double camZ,
                                               float partialTick, CallbackInfoReturnable<Boolean> cir) {
        if (CsgoNametagHider.shouldHidePassengerNameplate(entity)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void tacz$clearCnPassengerState(T entity, S state, float partialTick, CallbackInfo ci) {
        if (!CsgoNametagHider.shouldHidePassengerNameplate(entity)) return;
        state.nameTag = null;
        try {
            var invisible = EntityRenderState.class.getField("invisible");
            invisible.setBoolean(state, true);
        } catch (ReflectiveOperationException ignored) {
        }
    }
}
