package com.tacz.guns.client.bridge;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/** LR tinnitus driver: play the ring and report the ducking factor. */
@Environment(EnvType.CLIENT)
public final class Cs2FlashDeafen {
    private static volatile long startNs;
    private static volatile long durationNs;
    private static Cs2FlashRingingSound ringing;

    private Cs2FlashDeafen() {
    }

    public static void apply(float seconds) {
        Minecraft.getInstance().execute(() -> {
            if (!Float.isFinite(seconds) || seconds < 0.05f) {
                return;
            }
            long now = System.nanoTime();
            long next = (long) (Math.min(6.0f, seconds) * 1_000_000_000L);
            if (next <= remainingNs(now)) {
                return;
            }
            startNs = now;
            durationNs = next;
        });
    }

    public static void clear() {
        startNs = 0L;
        durationNs = 0L;
        ringing = null;
    }

    public static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || player.isSpectator() || player.getHealth() <= 0.0f) {
            clear();
            return;
        }
        if (remainingNs(System.nanoTime()) <= 0L) {
            ringing = null;
            return;
        }
        if (ringing == null || !client.getSoundManager().isActive(ringing)) {
            ringing = new Cs2FlashRingingSound();
            client.getSoundManager().play(ringing);
        }
    }

    public static float getVolumeFactor(SoundSource source) {
        boolean world = source != null && Cs2FlashDeafenPolicy.worldSource(source.name());
        return Cs2FlashDeafenPolicy.volumeFactor(false, world, remainingNs(System.nanoTime()));
    }

    public static boolean isRingingSound(SoundInstance sound) {
        return sound instanceof Cs2FlashRingingSound;
    }

    static long remainingNs(long now) {
        long start = startNs;
        if (start == 0L) {
            return 0L;
        }
        return Math.max(0L, start + durationNs - now);
    }
}
