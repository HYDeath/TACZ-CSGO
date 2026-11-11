package com.tacz.guns.mixin.client;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Entity.class, priority = 2000)
public class EntityStepSoundMixin {
    @Inject(method = "playStepSound", at = @At("HEAD"), cancellable = true)
    private void tacz$silenceVanillaStepsInMatch(BlockPos pos, BlockState state, CallbackInfo ci) {
        if (CsgoNametagHider.matchActive()) {
            ci.cancel();
        }
    }
}
