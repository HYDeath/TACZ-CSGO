package com.tacz.guns.client.bridge;

import com.tacz.guns.GunMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/**
 * In-head flash tinnitus. Must stay exempt from {@link Cs2FlashDeafen}
 * ducking or the ring ducks itself and the effect becomes silence.
 */
@Environment(EnvType.CLIENT)
public final class Cs2FlashRingingSound extends AbstractTickableSoundInstance {
    public static final Identifier RINGING_ID =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "csgo.flash_ringing");
    private static final SoundEvent RINGING = SoundEvent.createVariableRangeEvent(RINGING_ID);

    public Cs2FlashRingingSound() {
        super(RINGING, SoundSource.PLAYERS, RandomSource.create());
        this.looping = true;
        this.delay = 0;
        this.volume = 1.0F;
        this.pitch = 1.0F;
        this.relative = true;
        this.attenuation = SoundInstance.Attenuation.NONE;
    }

    @Override
    public void tick() {
        long remaining = Cs2FlashDeafen.remainingNs(System.nanoTime());
        if (Minecraft.getInstance().player == null || remaining <= 0L) {
            this.stop();
            return;
        }
        this.volume = Cs2FlashDeafenPolicy.ringingVolume(remaining);
    }
}
