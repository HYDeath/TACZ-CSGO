package com.tacz.guns.mixin.client.xaero;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Xaero 26.1 HUD entity radar ({@code RadarList}). Same class names on 26.1.2
 * minimap 25.3.x through 26.4.x; missing classes are skipped by the mixin plugin.
 */
@Mixin(targets = "xaero.hud.minimap.radar.state.RadarList", remap = false)
public abstract class XaeroRadarListMixin {
    @Inject(
            method = "add(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = true,
            require = 0
    )
    private void tacz$hideCsgoPlayers(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (CsgoNametagHider.shouldHideOnXaero(entity)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "getEntities", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void tacz$filterCsgoPlayers(CallbackInfoReturnable<Iterable<Entity>> cir) {
        Iterable<Entity> current = cir.getReturnValue();
        if (current == null || !CsgoNametagHider.matchActive()) return;
        List<Entity> kept = new ArrayList<>();
        boolean dropped = false;
        for (Entity entity : current) {
            if (CsgoNametagHider.shouldHideOnXaero(entity)) {
                dropped = true;
                continue;
            }
            kept.add(entity);
        }
        if (dropped) cir.setReturnValue(kept);
    }
}
