package com.tacz.guns.cs2data;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * The CS2 values of a gun while the player is in a CSGO match.
 *
 * <p>In a match the server works with the CS2 numbers of a gun that maps to a CS2 weapon
 * (magazine, fire rate, deploy and reload time), whatever the gun pack says. The client has to
 * work with the same numbers, or it plays shots and reloads the server never does.
 */
public final class Cs2Match {
    /** Kept up to date by the client tick; always false on a server. */
    public static volatile boolean active;

    private Cs2Match() {}

    /** The CS2 weapon behind a gun, or null outside a match and for guns CS2 does not have. */
    public static @Nullable Cs2WeaponDefinition weapon(@Nullable Identifier gunId) {
        return !active || gunId == null ? null : Cs2WeaponRegistry.get().resolveGun(gunId.toString());
    }

    /** @return how many times closer this step of the scope brings things, 0 when that is up to the gun pack */
    public static float zoom(@Nullable Identifier gunId, int step) {
        Cs2WeaponDefinition weapon = weapon(gunId);
        return weapon == null || weapon.zooms == null ? 0.0f : weapon.zooms[Math.floorMod(step, weapon.zooms.length)];
    }

    public static float aimSeconds(Identifier gunId, boolean aiming, float packSeconds) {
        Cs2WeaponDefinition weapon = weapon(gunId);
        if (weapon == null || weapon.zooms == null) return packSeconds;
        return (float) (aiming ? weapon.zoomInSeconds : weapon.zoomOutSeconds);
    }

    public static int magazine(Identifier gunId, int packCapacity) {
        Cs2WeaponDefinition weapon = weapon(gunId);
        return weapon != null && weapon.magazine > 0 ? weapon.magazine : packCapacity;
    }

    /** Whether no round fits in any more. In a match the one in the chamber is part of the magazine, in the packs it comes on top. */
    public static boolean full(Identifier gunId, int rounds, boolean chambered, int packCapacity) {
        Cs2WeaponDefinition weapon = weapon(gunId);
        boolean cs2 = weapon != null && weapon.magazine > 0;
        return rounds + (cs2 && chambered ? 1 : 0) >= (cs2 ? weapon.magazine : packCapacity);
    }
}
