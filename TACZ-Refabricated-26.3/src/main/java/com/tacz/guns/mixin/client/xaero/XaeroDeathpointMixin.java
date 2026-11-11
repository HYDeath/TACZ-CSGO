package com.tacz.guns.mixin.client.xaero;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Xaero creates the death marker client-side after a death packet. Prevent
 * creation in a CSGO match and remove stale death markers from the collected
 * list while the match is active.
 */
@Mixin(targets = "xaero.hud.minimap.waypoint.DeathpointHandler", remap = false)
public abstract class XaeroDeathpointMixin {
    @Inject(method = "createDeathpoint", at = @At("HEAD"), cancellable = true, require = 0)
    private void tacz$disableCsgoDeathpoint(CallbackInfo ci) {
        if (CsgoNametagHider.matchActive()) ci.cancel();
    }

}
