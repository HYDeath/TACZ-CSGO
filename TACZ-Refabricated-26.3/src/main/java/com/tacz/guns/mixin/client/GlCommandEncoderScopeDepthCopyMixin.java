package com.tacz.guns.mixin.client;

import com.mojang.renderpearl.api.pipeline.IndexType;
import com.tacz.guns.client.render.scope.ScopeDepthCopyState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the scope depth backup after vanilla/Iris bind the destination FBO and before glDraw*.
 */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlCommandEncoder")
public abstract class GlCommandEncoderScopeDepthCopyMixin {
    @Inject(method = "executeDraw", at = @At("HEAD"), cancellable = true, require = 0)
    private void tacz$copyScopeDepth(@Coerce Object glRenderPass,
                                     int i,
                                     int j,
                                     int k,
                                     IndexType indexType,
                                     int l,
                                     int m,
                                     CallbackInfo ci) {
        if (!ScopeDepthCopyState.beforeDraw()) {
            ci.cancel();
        }
    }
}
