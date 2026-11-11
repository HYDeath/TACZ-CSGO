package com.tacz.guns.mixin.client;

import com.tacz.guns.client.render.scope.ScopeDepthCopyState;
import com.tacz.guns.client.render.scope.ScopeRenderTypes;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.1.2 ran {@code ScopeDepthCopyState.begin} inside {@code RenderType.draw}. That method is gone;
 * the feature renderer draws a {@link PreparedRenderType} instead. Restore the same bracket so the
 * OpenGL command-encoder hook still sees the operation for this draw only.
 */
@Mixin(PreparedRenderType.class)
public abstract class PreparedRenderTypeScopeMixin {
    @Unique
    private static final ThreadLocal<Boolean> tacz$scopeDrawActive = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Shadow
    public abstract String name();

    @Inject(
            method = "draw(Lnet/minecraft/client/renderer/StagedVertexBuffer$ExecuteInfo;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V",
            at = @At("HEAD")
    )
    private void tacz$beginScopeDepthCopy(CallbackInfo ci) {
        ScopeDepthCopyState.Operation operation = ScopeRenderTypes.operationForDraw(this.name());
        if (operation == null) {
            return;
        }
        ScopeDepthCopyState.begin(operation);
        tacz$scopeDrawActive.set(Boolean.TRUE);
    }

    @Inject(
            method = "draw(Lnet/minecraft/client/renderer/StagedVertexBuffer$ExecuteInfo;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V",
            at = @At("RETURN")
    )
    private void tacz$endScopeDepthCopy(CallbackInfo ci) {
        if (!tacz$scopeDrawActive.get()) {
            return;
        }
        tacz$scopeDrawActive.set(Boolean.FALSE);
        ScopeDepthCopyState.end();
    }
}
