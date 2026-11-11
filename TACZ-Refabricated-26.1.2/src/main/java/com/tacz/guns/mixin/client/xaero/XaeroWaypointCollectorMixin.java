package com.tacz.guns.mixin.client.xaero;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Removes old Xaero death markers from the radar list during an arena match. */
@Mixin(targets = "xaero.hud.minimap.waypoint.WaypointCollector", remap = false)
public abstract class XaeroWaypointCollectorMixin {
    @Inject(method = "collect", at = @At("RETURN"), require = 0)
    private void tacz$removeCsgoDeathpoints(List<?> waypoints, CallbackInfo ci) {
        if (!CsgoNametagHider.matchActive() || waypoints == null) return;
        try {
            waypoints.removeIf(XaeroWaypointCollectorMixin::isDeathpoint);
        } catch (UnsupportedOperationException ignored) {
            // The creation hook still prevents new markers on immutable lists.
        }
    }

    private static boolean isDeathpoint(Object waypoint) {
        if (waypoint == null) return false;
        try {
            Object purpose = waypoint.getClass().getMethod("getPurpose").invoke(waypoint);
            return purpose != null && purpose.toString().contains("DEATH");
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }
}
