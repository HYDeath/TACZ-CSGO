package com.tacz.guns.mixin.client.xaero;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Hide Xaero minimap tracked-player icons for the duration of a CSGO match. */
@Mixin(targets = "xaero.hud.minimap.player.tracker.PlayerTrackerMinimapElementCollector", remap = false)
public abstract class XaeroMinimapTrackerCollectorMixin {
    @Inject(method = "getElements", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void tacz$hideCsgoTracked(CallbackInfoReturnable<Iterable<?>> cir) {
        if (CsgoNametagHider.hideXaeroTrackedPlayers()) {
            cir.setReturnValue(List.of());
        }
    }
}
