package com.tacz.guns.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.csgo.client.MatchKeys;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

/** Who hears of a key, see {@link MatchKeys}. */
@Mixin(KeyMapping.class)
public abstract class KeyMappingMixin implements com.tacz.guns.csgo.client.CsgoUseKey.Clicks {
    @org.spongepowered.asm.mixin.Shadow
    private int clickCount;

    @Override
    public void tacz$click() { clickCount++; }

    @WrapOperation(method = "click", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;forAllKeyMappings(Lcom/mojang/blaze3d/platform/InputConstants$Key;Ljava/util/function/Consumer;)V"))
    private static void tacz$click(InputConstants.Key key, Consumer<KeyMapping> counts, Operation<Void> original) {
        original.call(key, (Consumer<KeyMapping>) mapping -> {
            if (MatchKeys.clicks(key, mapping)) counts.accept(mapping);
        });
    }

    @WrapOperation(method = "set", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;forAllKeyMappings(Lcom/mojang/blaze3d/platform/InputConstants$Key;Ljava/util/function/Consumer;)V"))
    private static void tacz$set(InputConstants.Key key, Consumer<KeyMapping> sets, Operation<Void> original, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) boolean down) {
        original.call(key, down ? (Consumer<KeyMapping>) mapping -> {
            if (MatchKeys.reaches(key, mapping)) sets.accept(mapping);
        } : sets);
    }

    @WrapOperation(method = "setAll", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;shouldSetOnIngameFocus()Z"))
    private static boolean tacz$afterScreen(KeyMapping mapping, Operation<Boolean> original) {
        return original.call(mapping) && MatchKeys.reachesAfterScreen(mapping);
    }
}
