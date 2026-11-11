package com.tacz.guns.mixin.client.xaero;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Hide Xaero World Map tracked-player icons for the duration of a CSGO match. */
@Mixin(targets = "xaero.map.radar.tracker.PlayerTrackerMapElementCollector", remap = false)
public abstract class XaeroWorldMapTrackerCollectorMixin {
    @Inject(method = "getElements", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void tacz$hideCsgoTracked(CallbackInfoReturnable<Iterable<?>> cir) {
        if (CsgoNametagHider.hideXaeroTrackedPlayers()) {
            cir.setReturnValue(List.of());
        }
    }
}
