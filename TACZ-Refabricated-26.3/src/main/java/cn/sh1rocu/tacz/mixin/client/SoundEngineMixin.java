package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.api.mixin.ChannelAccessHandleInjection;
import cn.sh1rocu.tacz.util.SoundConsumerStorage;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.audio.Channel;
import com.mojang.blaze3d.audio.Library;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

@Environment(EnvType.CLIENT)
@Mixin(value = SoundEngine.class, priority = 2000)
public abstract class SoundEngineMixin {
    @Inject(method = "play", at = @At("HEAD"), cancellable = true)
    private void tacz$muteForeignMatchAudio(SoundInstance soundInstance,
                                            CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
        if (soundInstance == null || soundInstance.getIdentifier() == null) return;
        if (!com.tacz.guns.csgo.client.CsgoNametagHider.matchActive()) return;
        net.minecraft.resources.Identifier id = soundInstance.getIdentifier();
        if (com.tacz.guns.csgo.client.CsgoMatchSoundPolicy.shouldMute(id.getNamespace(), id.getPath())
                || com.tacz.guns.client.sound.HitSounds.replaces(id, soundInstance.getX(), soundInstance.getY(), soundInstance.getZ())) {
            cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
        }
    }

    @Inject(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At("RETURN"), cancellable = true)
    private void tacz$amplifyFootsteps(net.minecraft.client.resources.sounds.SoundInstance sound,
                                       CallbackInfoReturnable<Float> cir) {
        if (com.tacz.guns.config.client.SoundConfig.ENHANCED_FOOTSTEPS == null
                || !com.tacz.guns.config.client.SoundConfig.ENHANCED_FOOTSTEPS.get()) return;
        if (sound == null || sound.getIdentifier() == null) return;
        if (com.tacz.guns.csgo.client.CsgoNametagHider.matchActive()
                && !com.tacz.guns.csgo.client.CsgoMatchSoundPolicy.isOwned(
                sound.getIdentifier().getNamespace(), sound.getIdentifier().getPath())) {
            return;
        }
        String path = sound.getIdentifier().getPath();
        if (path.endsWith(".step") || path.endsWith("_step") || path.contains(".step.")) {
            cir.setReturnValue(cir.getReturnValue() * 1.25f);
        }
    }

    @Inject(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At("RETURN"), cancellable = true)
    private void tacz$deafenFlash(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
        if (sound == null || com.tacz.guns.client.bridge.Cs2FlashDeafen.isRingingSound(sound)) {
            return;
        }
        float factor = com.tacz.guns.client.bridge.Cs2FlashDeafen.getVolumeFactor(sound.getSource());
        if (factor >= 0.999f) {
            return;
        }
        cir.setReturnValue(cir.getReturnValue() * factor);
    }

    // From Kilt
    @Inject(method = "play", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/ChannelAccess$ChannelHandle;execute(Ljava/util/function/Consumer;)V", shift = At.Shift.AFTER))
    private void tacz$prepareChannelInfo(SoundInstance soundInstance, CallbackInfoReturnable<SoundEngine.PlayResult> ci, @Local ChannelAccess.ChannelHandle channelHandle, @Local Sound sound) {
        var injection = ((ChannelAccessHandleInjection) channelHandle);

        if (sound.shouldStream())
            injection.tacz$setPool(Library.Pool.STREAMING);
        else
            injection.tacz$setPool(Library.Pool.STATIC);

        injection.tacz$setSoundInstance(soundInstance);
        injection.tacz$setSoundEngine((SoundEngine) (Object) this);
    }

    // From Kilt
    @ModifyArg(method = "play", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/ChannelAccess$ChannelHandle;execute(Ljava/util/function/Consumer;)V"))
    private static Consumer<Channel> tacz$storeSourceConsumer(Consumer<Channel> consumer) {
        SoundConsumerStorage.soundConsumerChannels.add(consumer);
        return consumer;
    }

    // 暂时用不到
    // From Kilt
/*    @ModifyArg(method = "method_19758", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/ChannelAccess$ChannelHandle;execute(Ljava/util/function/Consumer;)V"))
    private static Consumer<Channel> tacz$storeStreamConsumer(Consumer<Channel> consumer) {
        SoundConsumerStorage.soundConsumerChannels.add(consumer);
        return consumer;
    }*/
}
