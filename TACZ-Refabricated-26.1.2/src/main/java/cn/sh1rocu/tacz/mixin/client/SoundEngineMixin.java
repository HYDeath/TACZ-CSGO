package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.api.mixin.ChannelAccessHandleInjection;
import cn.sh1rocu.tacz.util.SoundConsumerStorage;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.audio.Channel;
import com.mojang.blaze3d.audio.Library.Pool;
import com.tacz.guns.client.bridge.Cs2FlashDeafen;
import com.tacz.guns.config.client.SoundConfig;
import com.tacz.guns.csgo.client.CsgoMatchSoundPolicy;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import java.util.function.Consumer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.ChannelAccess.ChannelHandle;
import net.minecraft.client.sounds.SoundEngine.PlayResult;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.At.Shift;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Environment(EnvType.CLIENT)
@Mixin(value = SoundEngine.class, priority = 2000)
public abstract class SoundEngineMixin {
   @Inject(method = "play", at = @At("HEAD"), cancellable = true)
   private void tacz$muteForeignMatchAudio(SoundInstance soundInstance, CallbackInfoReturnable<PlayResult> cir) {
      if (soundInstance != null && soundInstance.getIdentifier() != null) {
         if (CsgoNametagHider.matchActive()) {
            Identifier id = soundInstance.getIdentifier();
            if (CsgoMatchSoundPolicy.shouldMute(id.getNamespace(), id.getPath())) {
               cir.setReturnValue(PlayResult.NOT_STARTED);
            }
         }
      }
   }

   @Inject(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F", at = @At("RETURN"), cancellable = true)
   private void tacz$amplifyFootsteps(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
      if (SoundConfig.ENHANCED_FOOTSTEPS != null && SoundConfig.ENHANCED_FOOTSTEPS.get()) {
         if (sound != null && sound.getIdentifier() != null) {
            if (!CsgoNametagHider.matchActive() || CsgoMatchSoundPolicy.isOwned(sound.getIdentifier().getNamespace(), sound.getIdentifier().getPath())) {
               String path = sound.getIdentifier().getPath();
               if (path.endsWith(".step") || path.endsWith("_step") || path.contains(".step.")) {
                  cir.setReturnValue((Float)cir.getReturnValue() * 1.25F);
               }
            }
         }
      }
   }

   @Inject(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F", at = @At("RETURN"), cancellable = true)
   private void tacz$deafenFlash(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
      if (sound != null && !Cs2FlashDeafen.isRingingSound(sound)) {
         float factor = Cs2FlashDeafen.getVolumeFactor(sound.getSource());
         if (!(factor >= 0.999F)) {
            cir.setReturnValue((Float)cir.getReturnValue() * factor);
         }
      }
   }

   @Inject(
      method = "play",
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/sounds/ChannelAccess$ChannelHandle;execute(Ljava/util/function/Consumer;)V",
         shift = Shift.AFTER
      )
   )
   private void tacz$prepareChannelInfo(
      SoundInstance soundInstance, CallbackInfoReturnable<PlayResult> ci, @Local ChannelHandle channelHandle, @Local Sound sound
   ) {
      ChannelAccessHandleInjection injection = (ChannelAccessHandleInjection)channelHandle;
      if (sound.shouldStream()) {
         injection.tacz$setPool(Pool.STREAMING);
      } else {
         injection.tacz$setPool(Pool.STATIC);
      }

      injection.tacz$setSoundInstance(soundInstance);
      injection.tacz$setSoundEngine((SoundEngine)(Object)this);
   }

   @ModifyArg(
      method = "play",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/ChannelAccess$ChannelHandle;execute(Ljava/util/function/Consumer;)V")
   )
   private static Consumer<Channel> tacz$storeSourceConsumer(Consumer<Channel> consumer) {
      SoundConsumerStorage.soundConsumerChannels.add(consumer);
      return consumer;
   }
}
