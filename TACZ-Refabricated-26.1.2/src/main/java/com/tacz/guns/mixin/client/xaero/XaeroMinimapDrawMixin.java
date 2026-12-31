package com.tacz.guns.mixin.client.xaero;

import com.tacz.guns.csgo.client.CsgoRadar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Does not draw the minimap in the corner while a match shows its own radar. Only this one frame is left out:
 * no setting of the mod is read or written, so the minimap is there again in the first frame after the match. The
 * world map is another class and stays as it is.
 */
@Mixin(targets = XaeroCompatMixinPlugin.MINIMAP_DRAWING, remap = false)
public abstract class XaeroMinimapDrawMixin {
    @Inject(method = XaeroCompatMixinPlugin.MINIMAP_DRAWS, at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void tacz$radarInstead(CallbackInfo ci) {
        if (CsgoRadar.hidesMinimap()) ci.cancel();
    }
}
