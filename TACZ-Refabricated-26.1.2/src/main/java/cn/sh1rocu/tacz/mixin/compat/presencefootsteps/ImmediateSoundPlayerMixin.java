package cn.sh1rocu.tacz.mixin.compat.presencefootsteps;

import com.tacz.guns.csgo.client.CsgoNametagHider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Presence Footsteps simulates 3P steps client-side and bypasses Entity.playStepSound. */
@Pseudo
@Mixin(targets = "eu.ha3.presencefootsteps.sound.player.ImmediateSoundPlayer", remap = false)
public abstract class ImmediateSoundPlayerMixin {
    @Inject(method = {"playSound", "playStep"}, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void tacz$blockPresenceFootstepsInMatch(CallbackInfo ci) {
        if (CsgoNametagHider.matchActive()) {
            ci.cancel();
        }
    }
}
