package com.tacz.guns.mixin.client;

import com.tacz.guns.csgo.client.CsgoKillerView;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Walk speed is server-authoritative and not scaled here. Only a dead player who looks at the killer stays in place. */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputWalkMixin extends ClientInput {
    @Inject(method = "tick", at = @At("TAIL"))
    private void tacz$stayAtTheKiller(CallbackInfo ci) {
        if (!CsgoKillerView.holds()) return;
        keyPresses = Input.EMPTY;
        moveVector = Vec2.ZERO;
    }
}
