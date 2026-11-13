package com.tacz.guns.cs2data;

import net.minecraft.resources.Identifier;

/**
 * Magazine size while the player is in a CSGO match.
 *
 * <p>In a match the server reloads a gun that maps to a CS2 weapon to the CS2
 * magazine size (AWP 5, M4A1-S 20), whatever the gun pack says. The client has
 * to agree, or it would start a reload on a magazine the server calls full.
 */
public final class Cs2MatchAmmo {
    /** Kept up to date by the client tick; always false on a server. */
    public static volatile boolean inMatch;

    private Cs2MatchAmmo() {}

    public static int magazine(Identifier gunId, int packCapacity) {
        if (!inMatch || gunId == null) return packCapacity;
        Cs2WeaponDefinition weapon = Cs2WeaponRegistry.get().resolveGun(gunId.toString());
        return weapon != null && weapon.magazine > 0 ? weapon.magazine : packCapacity;
    }
}
