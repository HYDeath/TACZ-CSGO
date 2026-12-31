package com.tacz.guns.mixin.client;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** In a match crouching does not stop anybody at an edge. The server takes the place the client reports. */
@Mixin(Player.class)
public abstract class PlayerEdgeMixin {
    @Inject(method = "maybeBackOffFromEdge", at = @At("HEAD"), cancellable = true)
    private void tacz$walkOff(Vec3 movement, MoverType type, CallbackInfoReturnable<Vec3> cir) {
        if ((Object) this instanceof LocalPlayer && CsgoNametagHider.matchActive()) cir.setReturnValue(movement);
    }
}
