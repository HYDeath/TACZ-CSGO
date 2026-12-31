package com.tacz.guns.mixin.client.iris;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.tacz.guns.compat.iris.IrisScopeMaskShader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.Map;

/**
 * 让新 Iris 的手部程序在镜片处挖空，做法见 {@link IrisScopeMaskShader}。
 *
 * <p>两处要挂的调用都在时才装（{@link IrisCompatMixinPlugin#hasBothHooks}）；老 Iris 走 {@link IrisShaderCreatorMixin}。</p>
 */
@Mixin(targets = "net.irisshaders.iris.pipeline.programs.ExtendedShader", remap = false)
public abstract class IrisWorldShaderMixin {
    /** 本次绘制绑定的「名字 → 贴图」，不在绘制时是空表。 */
    @Shadow
    private Map<String, Object> drawResources;

    /** 源码改完之后，Iris 才去查里面有哪些贴图，所以要在这里加。 */
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/irisshaders/iris/pipeline/transform/WorldShaderTransformer;patchMatrices(Ljava/util/Map;Z)Ljava/util/Map;"), require = 0)
    private Map<?, String> tacz$cutOutLens(Map<?, String> sources, boolean intensity, Operation<Map<?, String>> original, @Local(argsOnly = true) String name) {
        return IrisScopeMaskShader.patch(name, original.call(sources, intensity));
    }

    /** {@code finish()} 会检查每张贴图都有来源，所以要赶在它前面。 */
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/irisshaders/iris/samplers/ProgramSamplers;finish()V"), require = 0)
    private void tacz$bindScopeMask(@Coerce Object samplers, Operation<Void> original) {
        IrisScopeMaskShader.bind(this, samplers, () -> this.drawResources);
        original.call(samplers);
    }
}
