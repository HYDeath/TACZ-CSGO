package com.tacz.guns.mixin.client;

import net.minecraft.client.player.ClientInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Walk speed is server-authoritative. Keep this mixin registered but do not scale input. */
@Mixin(ClientInput.class)
public abstract class KeyboardInputWalkMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void tacz$noClientWalkScale(CallbackInfo ci) {
    }
}
