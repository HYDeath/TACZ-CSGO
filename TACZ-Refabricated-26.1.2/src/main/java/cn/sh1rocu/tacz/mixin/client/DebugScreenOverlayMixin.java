package cn.sh1rocu.tacz.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import com.tacz.guns.csgo.client.MatchHud;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** The coordinates and whatever else a player lets the game write into the corners: the radar stands below them. */
@Mixin(DebugScreenOverlay.class)
public class DebugScreenOverlayMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void tacz$nothingYet(CallbackInfo ci) { MatchHud.debugBegins(); }

    @Inject(method = "extractLines", at = @At("HEAD"))
    private void tacz$countLines(CallbackInfo ci, @Local(argsOnly = true) List<String> lines, @Local(argsOnly = true) boolean left) {
        MatchHud.debugLines(lines.size(), left);
    }
}
